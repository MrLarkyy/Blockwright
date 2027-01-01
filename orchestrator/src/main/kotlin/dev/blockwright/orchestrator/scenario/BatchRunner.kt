package dev.blockwright.orchestrator.scenario

import java.nio.file.Files
import java.nio.file.Path
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Runs each [ScenarioCase] [BatchOptions.repeat] times, as many at once as the options allow. All state of a batch
 * belongs to the coroutine that called [run]; the runs only send it what they came to. [onRunFinished] is called by
 * that coroutine only.
 */
class BatchRunner(
    private val runner: ScenarioRunner,
    private val options: BatchOptions,
    private val server: ScenarioServer? = null,
    private val target: ScenarioTarget? = null,
    /** Takes the logs of failed clients when the batch has no report directory. */
    private val logs: ClientLogStore? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val onRunFinished: (RunEntry) -> Unit = {},
) {
    private class Finished(val case: Int, val entry: RunEntry)

    @Volatile private var stopRequested = false

    private val evidence = options.reportDir?.let { RunEvidence(it, options.keepPassed) }

    /** No run starts after this, and [run] returns no result: an interrupted batch has no verdict. */
    fun stop() {
        stopRequested = true
    }

    /** Null when the batch was stopped. */
    suspend fun run(cases: List<ScenarioCase>): BatchResult? = coroutineScope {
        require(cases.all { RunAdmission.clientsOf(it.scenario).size <= options.maxClients }) {
            "a test needs more than ${options.maxClients} clients at once"
        }
        val admission = RunAdmission(options.maxClients, options.maxMemoryMiB, target)
        val started = IntArray(cases.size)
        val entries = List(cases.size) { ArrayList<RunEntry>() }
        val finished = Channel<Finished>(Channel.UNLIMITED)
        var active = 0

        fun startDue() {
            var index = 0
            while (!stopRequested && active < options.parallel && index < cases.size) {
                val done = started[index] == options.repeat ||
                    (options.untilFailure && entries[index].any { it.status != ResultStatus.PASSED })
                if (done) {
                    index++
                    continue
                }
                when (admission.tryAdmit(cases[index])) {
                    RunAdmission.Decision.ADMITTED -> {
                        val case = index
                        val number = ++started[index]
                        active++
                        launch(dispatcher) { finished.send(Finished(case, attempt(cases[case], case + 1, number))) }
                    }
                    RunAdmission.Decision.BLOCKED_BY_IDENTITY -> index++
                    RunAdmission.Decision.BLOCKED_BY_CAPACITY -> return
                }
            }
        }

        startDue()
        while (active > 0) {
            val next = finished.receive()
            active--
            admission.release(cases[next.case])
            entries[next.case] += next.entry
            if (!stopRequested) onRunFinished(next.entry)
            startDue()
        }
        if (stopRequested) {
            null
        } else {
            BatchResult(cases.mapIndexed { i, case -> TestResult(case.title, case.values, entries[i].sortedBy { it.run }) })
        }
    }

    private suspend fun attempt(case: ScenarioCase, test: Int, number: Int): RunEntry {
        val clock = TimeSource.Monotonic.markNow()
        val directory = try {
            evidence?.prepare(test, case.scenario.name, number)
        } catch (e: Exception) {
            return errorEntry(case, number, clock, "could not clear the run directory (${e::class.simpleName})")
        }
        // A run with a directory of its own keeps its logs there; else the run's name tells them apart.
        val runLogs = directory?.let { own -> ClientLogStore { own } }
            ?: logs?.prefixed(RunEvidence.runName(test, case.scenario.name, number))
        val result = try {
            runner.run(case.scenario, server, target, directory, awaitStop = true, logs = runLogs)
        } catch (e: CancellationException) {
            // A cancellation that is not this run's own would leave the scheduler waiting for an entry.
            currentCoroutineContext().ensureActive()
            return errorEntry(case, number, clock, e.message ?: e::class.simpleName, directory)
        } catch (e: Exception) {
            return errorEntry(case, number, clock, e.message ?: e::class.simpleName, directory)
        }
        val kept = try {
            // The JVM of an interrupted batch exits mid-write and would leave an empty directory behind.
            directory?.takeUnless { stopRequested }?.let { evidence?.keep(it, result) }
        } catch (e: Exception) {
            // The exception's own message carries the absolute path, which does not belong in a report.
            return errorEntry(case, number, clock, "could not write the evidence of the run (${e::class.simpleName})", logs = result.logs)
        }
        // A removed run directory took its logs with it.
        val keptLogs = if (directory != null && kept == null) emptyList() else result.logs
        return RunEntry(case.title, number, result.status, result.durationMs, firstFailure(result), kept, keptLogs)
    }

    private fun errorEntry(
        case: ScenarioCase,
        number: Int,
        clock: TimeSource.Monotonic.ValueTimeMark,
        message: String?,
        directory: Path? = null,
        logs: List<KeptLog> = emptyList(),
    ) = RunEntry(
        case.title,
        number,
        ResultStatus.ERROR,
        clock.elapsedNow().inWholeMilliseconds,
        message,
        directory?.takeIf { Files.exists(it) },
        logs,
    )

    private fun firstFailure(result: ScenarioResult): String? {
        if (result.status == ResultStatus.PASSED) return null
        return result.error
            ?: result.steps.firstOrNull { it.status in NOT_HELD && it.message != null }?.message
            ?: result.findings.firstOrNull()?.let { "${it.detector}: ${it.cause}" }
    }

    private companion object {
        /** A skipped step only says which other one stopped it. */
        val NOT_HELD = setOf(ResultStatus.FAILED, ResultStatus.ERROR)
    }
}
