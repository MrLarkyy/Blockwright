package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.api.LocalApi
import dev.blockwright.orchestrator.api.LocalApiOptions
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.orchestrator.scenario.BatchOptions
import dev.blockwright.orchestrator.scenario.BatchReports
import dev.blockwright.orchestrator.scenario.BatchResult
import dev.blockwright.orchestrator.scenario.BatchRunner
import dev.blockwright.orchestrator.scenario.ClientLogStore
import dev.blockwright.orchestrator.scenario.ResultStatus
import dev.blockwright.orchestrator.scenario.ScenarioCase
import dev.blockwright.orchestrator.scenario.ScenarioReports
import dev.blockwright.orchestrator.scenario.ScenarioResult
import dev.blockwright.orchestrator.scenario.ScenarioRunner
import java.io.PrintStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking

/**
 * `blockwright run`: loads and validates every file before anything starts (refused: exit 2, no client), then runs them
 * against the API of this process: one plain file once, anything else as a batch. Exit codes: docs/cli.md. The API, and
 * so every client, is closed on every path including a stop of the JVM.
 */
class RunCommand(
    private val options: RunOptions,
    private val out: PrintStream,
    private val err: PrintStream,
    private val startApi: (RunOptions) -> ApiServer = ::localApi,
) {
    private val resources = ReverseCloser { err.println("blockwright: $it") }
    private var interrupted = false
    private var batch: BatchRunner? = null

    // Left behind on purpose: the output names the files in it. A temporary directory is readable by its owner only.
    private val logs = ClientLogStore { options.reportDir ?: Files.createTempDirectory("blockwright-logs-") }

    fun run(): Int {
        val cases = try {
            RunInputs.load(options)
        } catch (e: RunInputs.Refused) {
            e.problems.forEach { err.println("blockwright: $it") }
            return EXIT_INVALID
        }
        val single = cases.singleOrNull()?.takeIf { it.row == null && options.repeat == 1 }
        val hook = Thread(::interrupt, "blockwright-shutdown")
        Runtime.getRuntime().addShutdownHook(hook)
        return try {
            val api = startApi(options).let(resources::add)
            if (single != null) runOnce(api, single) else runBatch(api, cases)
        } catch (e: Exception) {
            err.println("blockwright: ${e.message ?: e.javaClass.simpleName}")
            EXIT_ERROR
        } finally {
            resources.closeAll()
            try {
                Runtime.getRuntime().removeShutdownHook(hook)
            } catch (_: IllegalStateException) {
                // already shutting down: the hook is the one running
            }
        }
    }

    /** What a stop of the JVM does: no further run starts, then every client is closed. */
    internal fun interrupt() {
        synchronized(this) {
            interrupted = true
            batch?.stop()
        }
        resources.closeAll()
    }

    private fun runOnce(api: ApiServer, case: ScenarioCase): Int {
        val result = runBlocking {
            ScenarioRunner(api.sessions, api.events).run(case.scenario, target = options.server, artefacts = options.reportDir, logs = logs)
        }
        report(result)
        return exitCode(result.status)
    }

    private fun runBatch(api: ApiServer, cases: List<ScenarioCase>): Int {
        val output = BatchOutput(out)
        val settings = BatchOptions(
            maxMemoryMiB = options.maxMemoryMiB ?: MemoryLimit.defaultMiB(),
            repeat = options.repeat,
            untilFailure = options.untilFailure,
            parallel = options.parallel,
            maxClients = options.maxClients,
            keepPassed = options.keepPassed,
            reportDir = options.reportDir,
        )
        val runner = BatchRunner(
            ScenarioRunner(api.sessions, api.events),
            settings,
            target = options.server,
            logs = logs,
            onRunFinished = output::run,
        )
        synchronized(this) {
            batch = runner
            if (interrupted) runner.stop()
        }
        // No result: the batch was interrupted, so it has no verdict to report.
        val result = runBlocking { runner.run(cases) } ?: return EXIT_ERROR
        output.tests(result)
        options.reportDir?.let { output.written(BatchReports.write(result, settings, it)) }
        return exitCode(result.outcome)
    }

    private fun exitCode(outcome: BatchResult.Outcome) = when (outcome) {
        BatchResult.Outcome.STABLE -> EXIT_PASSED
        BatchResult.Outcome.UNSTABLE -> EXIT_UNSTABLE
        BatchResult.Outcome.FAILING -> EXIT_FAILED
        BatchResult.Outcome.ERROR -> EXIT_ERROR
    }

    private fun report(result: ScenarioResult) {
        out.println("scenario ${result.scenario}: ${result.status.name.lowercase()} (${result.findings.size} finding(s))")
        result.steps.filter { it.status != ResultStatus.PASSED && it.status != ResultStatus.SKIPPED }
            .forEach { err.println("blockwright: step ${it.index} ${it.kind}${on(it.client)}: ${it.status.name.lowercase()}${it.message?.let { m -> ": ${BatchOutput.printable(m)}" }.orEmpty()}") }
        result.findings.forEach {
            val where = it.step?.let { step -> "at step $step" } ?: "before the first step"
            err.println("blockwright: ${it.detector}${on(it.client)}: ${it.cause} $where (event ${it.seq})")
        }
        result.error?.let { err.println("blockwright: ${BatchOutput.printable(it)}") }
        result.logs.forEach { err.println("blockwright: ${BatchOutput.logLine(it)}") }
        options.reportDir?.let { dir ->
            result.images.forEach { out.println("wrote ${dir.resolve(it.file)}") }
            ScenarioReports.write(result, dir).forEach { out.println("wrote $it") }
        }
    }

    private fun on(client: String?) = client?.let { " ($it)" }.orEmpty()

    private fun exitCode(status: ResultStatus) = when (status) {
        ResultStatus.PASSED -> EXIT_PASSED
        ResultStatus.FAILED -> EXIT_FAILED
        else -> EXIT_ERROR
    }

    companion object {
        const val EXIT_PASSED = 0
        const val EXIT_FAILED = 1
        const val EXIT_INVALID = 2
        const val EXIT_ERROR = 3
        const val EXIT_UNSTABLE = 4

        private fun localApi(options: RunOptions): ApiServer {
            val agent = options.agentJar ?: InstalledAgent.path()
            check(Files.isRegularFile(agent)) { "the agent jar '$agent' does not exist; pass --agent-jar" }
            val pool = PoolConfig(maxClients = options.maxClients)
            return LocalApi.start(LocalApiOptions(agent, BuildInfo.minecraftVersion, pool = pool))
        }
    }
}
