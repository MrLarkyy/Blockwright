package dev.blockwright.orchestrator.session

import dev.blockwright.launcher.launch.ClientLaunchConfig
import dev.blockwright.launcher.launch.LaunchProfile
import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.pool.ClientPool
import dev.blockwright.orchestrator.pool.SpawnRequest
import dev.blockwright.protocol.ResourcePackPolicy
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.await
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The use cases of the API: sessions, each backed by one pooled client. Callers pass plain values and get [Session]s,
 * [AgentOutcome]s or a [SessionException]; invalid values throw [IllegalArgumentException]; a full or closed pool throws
 * its own exception from [create]. A session ends once, with one `session_ended` event, whichever way it ends first.
 */
class SessionService(
    private val pool: ClientPool,
    private val bus: EventBus,
    private val requestTimeout: Duration = 10.seconds,
    private val identities: Identities = Identities(),
    private val screenshotTimeout: Duration = 120.seconds,
) {
    private val sessions = ConcurrentHashMap<String, Session>()
    private val retired = ArrayDeque<String>()

    /** Reserves a client and returns the session in state `starting`; it turns `ready` when the client joined the server. */
    fun create(request: SessionRequest): Session {
        val profile = profile(request.profile)
        val policy = policy(request.resourcePackPolicy)
        validate(request)
        val reservation = identities.reserve(request.host, request.port, identityOf(request))
        val identity = reservation.identity
        val session = Session(UUID.randomUUID().toString(), request.host, request.port, identity, profile.agentProfile, policy, Instant.now())
        session.reservation = reservation
        session.client = try {
            pool.spawn(
                SpawnRequest(request.host, request.port, identity.name, profile, identity.uuid.takeIf { identity.type == IdentityType.MICROSOFT }?.toString(), policy),
                SessionClientListener(session, bus, ::finish),
            )
        } catch (e: Exception) {
            reservation.release()
            throw e
        }
        sessions[session.id] = session
        bus.publish(session.id, EventPayload.SessionStarted)
        session.announced.countDown()
        return session
    }

    fun get(id: String): Session = sessions[id] ?: throw SessionException.NotFound(id)

    /** The retained events of the session after [after]; an unknown session is not found. */
    fun events(id: String, after: Long): List<ApiEvent> = bus.recent(get(id).id, after)

    fun list(): List<Session> = ArrayList(sessions.values).sortedBy { it.createdAt }

    /** Ends the session as released and stops its client in the background; ending an ended session changes nothing. */
    fun end(id: String): Session {
        return release(get(id))
    }

    private fun release(session: Session): Session {
        finish(session, EndReason.RELEASED, null)
        session.clientId?.let(pool::release)
        return session
    }

    fun clients(): List<ClientInfo> {
        val byClient = sessions.values.mapNotNull { s -> s.clientId?.let { it to s.id } }.toMap()
        return pool.health().map { ClientInfo(it.id, byClient[it.id], it.health, it.pid) }
    }

    suspend fun act(id: String, action: SessionAction): AgentOutcome =
        execute(id, { action.request(it) }, action.timeout(requestTimeout))

    suspend fun query(id: String, query: SessionQuery): AgentOutcome = execute(id, { query.request(it) }, requestTimeout)

    /**
     * Has the client render one frame offscreen and returns it in [format]. Only a `snapshot` session can; any other is
     * refused here, before a request is sent. Invalid sizes throw [IllegalArgumentException]; the file the agent wrote is read
     * from its directory by the request's own id and is gone afterwards, whatever the outcome.
     */
    suspend fun screenshot(id: String, width: Int?, height: Int?, format: ImageFormat): ScreenshotResult {
        Screenshot(0, width ?: Screenshot.DEFAULT_WIDTH, height ?: Screenshot.DEFAULT_HEIGHT)
        val session = get(id)
        if (session.profile != SNAPSHOT_PROFILE) throw SessionException.UnsupportedProfile(id, session.profile)
        val wantedWidth = width ?: Screenshot.DEFAULT_WIDTH
        val wantedHeight = height ?: Screenshot.DEFAULT_HEIGHT
        var requestId = 0L
        val outcome = execute(id, {
            requestId = it
            Screenshot(it, wantedWidth, wantedHeight)
        }, screenshotTimeout)
        val directory = session.clientId?.let(pool::screenshotDir)
        try {
            val taken = (outcome as? AgentOutcome.Replied)?.reply as? ScreenshotTaken ?: return ScreenshotResult.Refused(outcome)
            if (directory == null) throw SessionException.AgentFailed("the client has no screenshot directory")
            val png = ScreenshotFiles.read(directory, requestId, taken.bytes)
            val image = ScreenshotImage(ImageEncoder.encode(png, format, wantedWidth, wantedHeight), format, taken.frames, taken.framesTotal, taken.complete)
            return ScreenshotResult.Taken(image)
        } finally {
            if (directory != null) ScreenshotFiles.delete(directory, requestId)
        }
    }

    /** Ends every session; the pool is closed separately. */
    fun close() {
        ArrayList(sessions.values).forEach { release(it) }
    }

    private suspend fun execute(id: String, build: (Long) -> AgentRequest, timeout: Duration): AgentOutcome {
        val session = get(id)
        val link = ready(session)
        val request = build(session.nextRequestId())
        val answer = try {
            link.request(request, timeout).await()
        } catch (_: TimeoutException) {
            return AgentOutcome.TimedOut
        } catch (_: IllegalStateException) {
            // A cancelled wait is an IllegalStateException too, and has to stay a cancellation.
            currentCoroutineContext().ensureActive()
            throw SessionException.Ended(id)
        }
        return when (answer) {
            is AgentReply -> AgentOutcome.Replied(answer)
            is ErrorMessage -> AgentOutcome.Failed(answer.code, Texts.cut(answer.message).orEmpty())
            else -> AgentOutcome.Failed(ErrorCode.INTERNAL_ERROR, "unexpected answer")
        }
    }

    private fun ready(session: Session): AgentLink {
        when (session.state) {
            SessionState.ENDED -> throw SessionException.Ended(session.id)
            SessionState.STARTING -> throw SessionException.NotReady(session.id)
            SessionState.READY -> Unit
        }
        return session.link ?: throw SessionException.NotReady(session.id)
    }

    private fun finish(session: Session, reason: EndReason, detail: String?) {
        if (!session.end(reason, detail)) return
        bus.publish(session.id, EventPayload.SessionEnded(reason.wire, detail))
        retire(session)
    }

    private fun retire(session: Session) {
        synchronized(retired) {
            retired.addLast(session.id)
            while (retired.size > MAX_ENDED_KEPT) {
                val old = retired.removeFirst()
                sessions.remove(old)
                bus.forget(old)
            }
        }
    }

    private fun identityOf(request: SessionRequest): IdentityRequest {
        require(request.username == null || request.identity == null) { "give either username or identity, not both" }
        return request.identity ?: IdentityRequest.OfflineName(request.username ?: generatedName())
    }

    private fun validate(request: SessionRequest) {
        require(ClientLaunchConfig.isValidHost(request.host)) { "host must be a host name or IP address" }
        require(request.port in 1..MAX_PORT) { "port must be 1-$MAX_PORT" }
    }

    private fun profile(name: String?): LaunchProfile {
        val wanted = name ?: LaunchProfile.LOGIC.agentProfile
        return LaunchProfile.entries.firstOrNull { it.agentProfile == wanted }
            ?: throw IllegalArgumentException("profile must be one of ${LaunchProfile.entries.joinToString { it.agentProfile }}")
    }

    private fun policy(name: String?): ResourcePackPolicy {
        val wanted = name ?: ResourcePackPolicy.ACCEPT.wire
        return ResourcePackPolicy.entries.firstOrNull { it.wire == wanted }
            ?: throw IllegalArgumentException("resourcePackPolicy must be one of ${ResourcePackPolicy.entries.joinToString { it.wire }}")
    }

    private fun generatedName() = "bw_" + UUID.randomUUID().toString().take(GENERATED_SUFFIX)

    companion object {
        /** The only profile that renders, so the only one that can take screenshots. */
        internal const val SNAPSHOT_PROFILE = "snapshot"
        private const val MAX_PORT = 65535
        private const val MAX_ENDED_KEPT = 100
        private const val GENERATED_SUFFIX = 8
    }
}
