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
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlinx.coroutines.runBlocking

/**
 * `blockwright run`: loads and validates every file before anything starts (refused: exit 2, no client), then runs them
 * against the API of this process: one plain file once, anything else as a batch. With `--paper` a server is started
 * first. Exit codes: docs/cli.md. The API, and so every client, and then the server are closed on every path including a
 * stop of the JVM.
 */
class RunCommand(
    private val options: RunOptions,
    private val out: PrintStream,
    private val err: PrintStream,
    private val startServer: (RunOptions, Path) -> RunServer = { run, logs -> RunServer.paper(run, logs) { err.println("blockwright: $it") } },
    private val startApi: (RunOptions) -> ApiServer = ::localApi,
) {
    private val resources = ReverseCloser { err.println("blockwright: ${BatchOutput.printable(it)}") }
    private var interrupted = false
    private var batch: BatchRunner? = null

    // The temporary log directory of a single run, until its report names the files in it.
    private var unnamedLogs: Path? = null

    // The thread inside startServer, so a stop can interrupt it; serverStarted opens once it has handed over or failed.
    private var starting: Thread? = null
    private val serverStarted = CountDownLatch(1)
    private val serverLogs = ServerLogs(options.reportDir) { err.println("blockwright: $it") }

    // Left behind on purpose: the output names the files in it. A temporary directory is readable by its owner only.
    private val logs = ClientLogStore { options.reportDir ?: temporaryLogs() }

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
        var exit = EXIT_ERROR
        return try {
            val server = if (options.paper == null) null else startPaper()
            if (synchronized(this) { interrupted }) return EXIT_ERROR
            val api = startApi(options).let(resources::add)
            exit = if (single != null) runOnce(api, server, single) else runBatch(api, server, cases)
            exit
        } catch (e: Exception) {
            // Whatever a stop cuts short fails, which is no news; else the message can carry lines of the server's console.
            if (!synchronized(this) { interrupted }) {
                (e.message ?: e.javaClass.simpleName).lines().forEach { line -> err.println("blockwright: ${line.filterNot(Char::isISOControl)}") }
            }
            EXIT_ERROR
        } finally {
            resources.closeAll()
            serverLogs.finish(keep = exit != EXIT_PASSED && !synchronized(this) { interrupted })
            removeUnnamedLogs()
            try {
                Runtime.getRuntime().removeShutdownHook(hook)
            } catch (_: IllegalStateException) {
                // already shutting down: the hook is the one running
            }
        }
    }

    /** What a stop of the JVM does: no further run starts, then every client and the server are closed. */
    internal fun interrupt() {
        val serverStarting = synchronized(this) {
            interrupted = true
            batch?.stop()
            starting?.also { it.interrupt() } != null
        }
        // Outside the lock: the starting thread needs it to hand over.
        if (serverStarting) serverStarted.await(START_STOP_SECONDS, TimeUnit.SECONDS)
        resources.closeAll()
        serverLogs.finish(keep = false)
        // Here too: a JVM that is shutting down may never reach the end of [run].
        removeUnnamedLogs()
    }

    /** A stopped run prints no paths, so it creates no log directory nobody would hear of. */
    private fun temporaryLogs(): Path = synchronized(this) {
        if (interrupted) throw IOException("the run was stopped")
        Files.createTempDirectory("blockwright-logs-").also { if (batch == null) unnamedLogs = it }
    }

    @OptIn(ExperimentalPathApi::class)
    private fun removeUnnamedLogs() {
        val unnamed = synchronized(this) { unnamedLogs.takeIf { interrupted } } ?: return
        runCatching { unnamed.deleteRecursively() }
    }

    /** Null when a stop came first. */
    private fun startPaper(): RunServer? {
        // A missing agent jar must not cost a server start.
        requireAgentJar(options)
        val version = checkNotNull(options.paper)
        synchronized(this) {
            if (interrupted) return null
            starting = Thread.currentThread()
        }
        try {
            if (version != BuildInfo.minecraftVersion) {
                err.println("blockwright: the client is ${BuildInfo.minecraftVersion}, the server is Paper $version")
            }
            err.println("blockwright: starting Paper $version; the first start downloads it")
            val server = resources.add(startServer(options, serverLogs.directory()))
            err.println("blockwright: Paper is ready on ${server.target.host}:${server.target.port}")
            return server
        } finally {
            synchronized(this) {
                starting = null
                Thread.interrupted()
            }
            serverStarted.countDown()
        }
    }

    private fun runOnce(api: ApiServer, server: RunServer?, case: ScenarioCase): Int {
        val result = runBlocking {
            ScenarioRunner(api.sessions, api.events).run(
                case.scenario, target = server?.target ?: options.server, artefacts = options.reportDir, logs = logs,
                server = server?.scenarioServer,
            )
        }
        // A stopped run has no verdict to report.
        synchronized(this) {
            if (interrupted) return EXIT_ERROR
            // The report names them.
            unnamedLogs = null
        }
        report(result)
        return exitCode(result.status)
    }

    private fun runBatch(api: ApiServer, server: RunServer?, cases: List<ScenarioCase>): Int {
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
            target = server?.target ?: options.server,
            server = server?.scenarioServer,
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

        // Killing the started server, draining its console and about 10 s of retries to delete its run directory.
        private const val START_STOP_SECONDS = 30L

        private fun requireAgentJar(options: RunOptions): Path {
            val agent = options.agentJar ?: InstalledAgent.path()
            check(Files.isRegularFile(agent)) { "the agent jar '$agent' does not exist; pass --agent-jar" }
            return agent
        }

        private fun localApi(options: RunOptions): ApiServer {
            val agent = requireAgentJar(options)
            val pool = PoolConfig(maxClients = options.maxClients)
            return LocalApi.start(LocalApiOptions(agent, BuildInfo.minecraftVersion, pool = pool))
        }
    }
}
