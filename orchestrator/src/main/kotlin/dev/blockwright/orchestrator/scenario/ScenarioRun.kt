package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.Session
import dev.blockwright.orchestrator.session.SessionService
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** One run of a scenario on its session: the event pump, the steps and the verdict. Built by [ScenarioRunner]. */
internal class ScenarioRun(
    private val scenario: Scenario,
    private val target: ScenarioTarget,
    private val session: Session,
    private val service: SessionService,
    private val bus: EventBus,
    private val server: ScenarioServer?,
    private val detectors: List<Detector>,
    private val images: ImageStore?,
) {
    private val log = EventLog()
    private val findings = ArrayList<Finding>()
    private val results = ArrayList<StepResult>()
    private val abort = CompletableDeferred<String>()
    private val releasing = AtomicBoolean(false)

    @Volatile private var currentStep: Int? = null

    @Volatile private var inFlight: Pair<Int, TimeMark>? = null

    @Volatile private var broken: String? = null

    init {
        session.whenEnded.thenAccept { reason -> if (!releasing.get()) abort.complete("the session ended: ${reason.wire}") }
    }

    suspend fun execute(started: Instant, clock: TimeMark): ScenarioResult {
        val events = SessionEvents(bus, session.id)
        try {
            val verdict = coroutineScope {
                val pump = launch(Dispatchers.Default) {
                    try {
                        events.collect(::observe)
                    } catch (e: EventsLostException) {
                        abort.complete(e.message.orEmpty())
                    }
                }
                val body = async { runSteps() }
                val outcome = withTimeoutOrNull(scenario.timeoutSeconds.seconds) {
                    select<String> {
                        body.onAwait { COMPLETED }
                        abort.onAwait { it }
                    }
                }
                body.cancelAndJoin()
                pump.cancelAndJoin()
                events.drain(::observe)
                when (outcome) {
                    null -> timeoutMessage()
                    COMPLETED -> broken
                    else -> outcome
                }
            }
            return result(started, clock, verdict)
        } finally {
            events.close()
        }
    }

    /** Ends the session; its `session_ended` is expected, not a failure. */
    fun release() {
        releasing.set(true)
        service.end(session.id)
    }

    private companion object {
        const val COMPLETED = ""
    }

    private fun timeoutMessage() = "the scenario did not finish within ${scenario.timeoutSeconds} s"

    private fun observe(event: ApiEvent) {
        for (detector in detectors) {
            detector.observe(event)?.let { synchronized(findings) { findings += it.copy(step = currentStep) } }
        }
        log.add(event)
    }

    private suspend fun runSteps() {
        log.await(0) { it.type == ApiEventType.SESSION_READY }
        val executor = StepExecutor(service, session.id, session.username, target, server, log, images)
        for ((index, step) in scenario.steps.withIndex()) {
            val mark = TimeSource.Monotonic.markNow()
            currentStep = index
            inFlight = index to mark
            val outcome = try {
                executor.execute(index, step)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                StepOutcome.Broken("${e.javaClass.simpleName}: ${e.message}")
            }
            inFlight = null
            val (status, message) = when (outcome) {
                StepOutcome.Passed -> ResultStatus.PASSED to null
                is StepOutcome.Failed -> ResultStatus.FAILED to outcome.message
                is StepOutcome.Broken -> ResultStatus.ERROR to outcome.message
            }
            results += StepResult(index, step.kind, status, mark.elapsedNow().inWholeMilliseconds, message)
            if (outcome is StepOutcome.Broken) broken = "step $index (${step.kind}): ${outcome.message}"
            if (status != ResultStatus.PASSED) return
        }
    }

    private fun result(started: Instant, clock: TimeMark, error: String?): ScenarioResult {
        val steps = results.toMutableList()
        inFlight?.let { (index, mark) ->
            steps += StepResult(index, scenario.steps[index].kind, ResultStatus.ERROR, mark.elapsedNow().inWholeMilliseconds, error)
        }
        for (index in steps.size until scenario.steps.size) steps += StepResult(index, scenario.steps[index].kind, ResultStatus.SKIPPED, 0)
        val seen = synchronized(findings) { findings.toList() }
        val status = when {
            error != null -> ResultStatus.ERROR
            steps.any { it.status == ResultStatus.FAILED } || seen.isNotEmpty() -> ResultStatus.FAILED
            else -> ResultStatus.PASSED
        }
        return ScenarioResult(
            scenario.name, status, started.toString(), clock.elapsedNow().inWholeMilliseconds, session.id, session.username,
            detectors.map { it.name }, steps, seen, error, images?.list().orEmpty(),
        )
    }
}
