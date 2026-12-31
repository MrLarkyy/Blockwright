package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.Session
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException

/**
 * What belongs to one client of a run: its session, event log, detectors, executor and findings. [name] is null in a
 * scenario without `clients`. One coroutine runs its steps at a time.
 */
internal class ClientRun(
    val name: String?,
    val session: Session,
    private val detectors: List<Detector>,
    bus: EventBus,
    executor: (EventLog) -> StepExecutor,
) : AutoCloseable {
    private val events = SessionEvents(bus, session.id)
    private val log = EventLog()
    private val executor = executor(log)
    private val findings = ArrayList<Finding>()

    @Volatile private var currentStep: Int? = null

    /** The step that is running and when it began; stays set when the step was interrupted. */
    @Volatile var inFlight: Pair<Int, ComparableTimeMark>? = null
        private set

    @Volatile var ready = false
        private set

    /** When the client reached the last sync it arrived at. */
    @Volatile var arrivedAt: ComparableTimeMark? = null
        private set

    val detectorNames get() = detectors.map { it.name }

    /** Takes in the session's events until cancelled; throws [EventsLostException] when some were lost. */
    suspend fun pump() = events.collect(::observe)

    /** Takes in what was published and not yet seen; call it once [pump] has stopped. */
    fun drain() = events.drain(::observe)

    suspend fun awaitReady() {
        log.await(0) { it.type == ApiEventType.SESSION_READY }
        ready = true
    }

    suspend fun execute(index: Int, step: ScenarioStep): StepResult {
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
        return StepResult(index, step.kind, status, mark.elapsedNow().inWholeMilliseconds, message, name)
    }

    /** The client waits at the sync with step index [index]. */
    fun arriveAt(index: Int) {
        currentStep = index
        arrivedAt = TimeSource.Monotonic.markNow()
    }

    /** Every client arrived at the sync, and a new segment begins. */
    fun passSync() = executor.passSync()

    fun findings(): List<Finding> = synchronized(findings) { findings.toList() }

    override fun close() = events.close()

    private fun observe(event: ApiEvent) {
        for (detector in detectors) {
            detector.observe(event)?.let { synchronized(findings) { findings += it.copy(step = currentStep, client = name) } }
        }
        log.add(event)
    }
}
