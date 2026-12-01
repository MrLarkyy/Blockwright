package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.pool.ClientHandle
import dev.blockwright.protocol.ResourcePackPolicy
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * One API session, backed by one pooled client. The state only moves `starting -> ready -> ended` and
 * `starting -> ended`; [end] succeeds for its first caller only, which is what makes `session_ended` happen once.
 */
class Session internal constructor(
    val id: String,
    val host: String,
    val port: Int,
    val identity: SessionIdentity,
    val profile: String,
    val resourcePackPolicy: ResourcePackPolicy,
    val createdAt: Instant,
) {
    private val lock = Any()
    private val requestIds = AtomicLong()
    private val firstLogin = AtomicBoolean()
    private var currentState = SessionState.STARTING
    private var reason: EndReason? = null
    private var reasonDetail: String? = null

    /** Completes with the end reason, once. */
    val whenEnded = CompletableFuture<EndReason>()

    internal val announced = CountDownLatch(1)

    /** The name this session holds; given back before [whenEnded] completes, so a caller waiting for the end can reuse it. */
    @Volatile internal var reservation: Identities.Reservation? = null

    @Volatile internal var link: AgentLink? = null

    @Volatile internal var client: ClientHandle? = null

    val username: String get() = identity.name
    val uuid: UUID get() = identity.uuid

    val state: SessionState get() = synchronized(lock) { currentState }
    val endReason: EndReason? get() = synchronized(lock) { reason }
    val endDetail: String? get() = synchronized(lock) { reasonDetail }
    val clientId: String? get() = client?.id

    /** True for the first login of this session's client only; later ones are reconnects. */
    internal fun markFirstLogin(): Boolean = firstLogin.compareAndSet(false, true)

    /** A request id unique on this session's link. */
    internal fun nextRequestId(): Long = requestIds.incrementAndGet()

    /** True when this call moved the session from starting to ready. */
    internal fun markReady(): Boolean = synchronized(lock) {
        if (currentState != SessionState.STARTING) return false
        currentState = SessionState.READY
        true
    }

    /** True for the first caller only. */
    internal fun end(why: EndReason, detail: String?): Boolean {
        synchronized(lock) {
            if (currentState == SessionState.ENDED) return false
            currentState = SessionState.ENDED
            reason = why
            reasonDetail = detail
        }
        reservation?.release()
        whenEnded.complete(why)
        return true
    }
}
