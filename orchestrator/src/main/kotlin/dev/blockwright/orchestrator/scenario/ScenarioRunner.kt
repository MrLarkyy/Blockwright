package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.IdentityRequest
import dev.blockwright.orchestrator.session.SessionRequest
import dev.blockwright.orchestrator.session.SessionService
import java.nio.file.Path
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Runs a [Scenario] against one fresh session of the in-process [SessionService]. The session is ended in every outcome,
 * and nothing is left subscribed. [detectors] makes the detectors of one run.
 */
class ScenarioRunner(
    private val service: SessionService,
    private val bus: EventBus,
    private val detectors: () -> List<Detector> = { listOf(LoadingScreenDetector()) },
) {
    /**
     * [target] overrides the scenario's server; one of the two must exist. [server] serves the `console` and `op` steps.
     * `screenshot` steps write into [artefacts], which a scenario that has one must be given.
     */
    suspend fun run(scenario: Scenario, server: ScenarioServer? = null, target: ScenarioTarget? = null, artefacts: Path? = null): ScenarioResult {
        val where = requireNotNull(target ?: scenario.server) { "the scenario names no server and none was given" }
        require(artefacts != null || scenario.steps.none { it is ScreenshotStep }) { "the scenario takes screenshots and no artefact directory was given" }
        val started = Instant.now()
        val clock = TimeSource.Monotonic.markNow()
        val active = (if (scenario.detectors.loadingScreen) detectors() else emptyList())
        val session = try {
            service.create(request(scenario.client, where))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ScenarioResult(scenario.name, ResultStatus.ERROR, started.toString(), clock.elapsedNow().inWholeMilliseconds, detectors = active.map { it.name }, error = "no session: ${e.message}")
        }
        val run = ScenarioRun(scenario, where, session, service, bus, server, active, artefacts?.let(::ImageStore))
        try {
            return run.execute(started, clock)
        } finally {
            withContext(NonCancellable) { run.release() }
        }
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
