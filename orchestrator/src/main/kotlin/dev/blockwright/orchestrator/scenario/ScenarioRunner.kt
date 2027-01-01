package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.IdentityRequest
import dev.blockwright.orchestrator.session.Session
import dev.blockwright.orchestrator.session.SessionRequest
import dev.blockwright.orchestrator.session.SessionService
import java.nio.file.Path
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext

/**
 * Runs a [Scenario] against fresh sessions of the in-process [SessionService], one per client. They are ended in every
 * outcome, and nothing is left subscribed. [detectors] makes the detectors of one client.
 */
class ScenarioRunner(
    private val service: SessionService,
    private val bus: EventBus,
    private val detectors: () -> List<Detector> = { listOf(LoadingScreenDetector()) },
) {
    /**
     * [target] overrides the scenario's server; one of the two must exist. [server] serves the `console` and `op` steps.
     * `screenshot` steps write into [artefacts], which a scenario that has one must be given. With [awaitStop] a result
     * is returned only once the run's clients have stopped and their pool slots are free.
     */
    suspend fun run(
        scenario: Scenario,
        server: ScenarioServer? = null,
        target: ScenarioTarget? = null,
        artefacts: Path? = null,
        awaitStop: Boolean = false,
    ): ScenarioResult {
        val sessions = ArrayList<Pair<String?, Session>>()
        val result = try {
            play(scenario, server, target, artefacts, sessions)
        } finally {
            withContext(NonCancellable) { sessions.forEach { (_, session) -> runCatching { service.end(session.id) } } }
        }
        // A copy, because a cancelled await cancels the future it waits on, and the pool waits on that one to close.
        if (awaitStop) sessions.forEach { (_, session) -> session.client?.stopped?.copy()?.await() }
        return result
    }

    private suspend fun play(
        scenario: Scenario,
        server: ScenarioServer?,
        target: ScenarioTarget?,
        artefacts: Path?,
        sessions: MutableList<Pair<String?, Session>>,
    ): ScenarioResult {
        val where = requireNotNull(target ?: scenario.server) { "the scenario names no server and none was given" }
        require(artefacts != null || scenario.steps.none { it is ScreenshotStep }) { "the scenario takes screenshots and no artefact directory was given" }
        val started = Instant.now()
        val clock = TimeSource.Monotonic.markNow()
        val active = { if (scenario.detectors.loadingScreen) detectors() else emptyList() }
        val declared: List<Pair<String?, ScenarioClient>> =
            if (scenario.clients.isEmpty()) listOf(null to scenario.client) else scenario.clients.map { (name, client) -> name to client }
        for ((name, client) in declared) {
            val session = try {
                service.create(request(client, where))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val who = name?.let { " for client $it" }.orEmpty()
                return ScenarioResult(
                    scenario.name, ResultStatus.ERROR, started.toString(), clock.elapsedNow().inWholeMilliseconds,
                    error = "no session$who: ${e.message}", clients = neverJoined(scenario, sessions),
                )
            }
            sessions += name to session
        }
        return ScenarioRun(scenario, where, sessions, service, bus, server, active, artefacts?.let(::ImageStore)).execute(started, clock)
    }

    /** The entries of a run that ended before any client joined; null in a scenario without `clients`. */
    private fun neverJoined(scenario: Scenario, sessions: List<Pair<String?, Session>>): List<ClientResult>? {
        if (scenario.clients.isEmpty()) return null
        val created = sessions.toMap()
        return scenario.clients.keys.map { ClientResult(it, ResultStatus.ERROR, created[it]?.id, created[it]?.username) }
    }

    private fun request(client: ScenarioClient, target: ScenarioTarget): SessionRequest {
        val identity = client.identity
        val requested = when (identity.type) {
            "microsoft" -> IdentityRequest.MicrosoftAccount(identity.account.orEmpty())
            else -> identity.name?.let { IdentityRequest.OfflineName(it) } ?: IdentityRequest.OfflinePool(identity.pool.orEmpty())
        }
        return SessionRequest(target.host, target.port, null, client.profile, requested, client.resourcePackPolicy)
    }
}
