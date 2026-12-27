package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.api.LocalApi
import dev.blockwright.orchestrator.api.LocalApiOptions
import dev.blockwright.orchestrator.scenario.ResultStatus
import dev.blockwright.orchestrator.scenario.ScenarioInvalidException
import dev.blockwright.orchestrator.scenario.ScenarioLoadOptions
import dev.blockwright.orchestrator.scenario.ScenarioLoader
import dev.blockwright.orchestrator.scenario.ScenarioReports
import dev.blockwright.orchestrator.scenario.ScenarioResult
import dev.blockwright.orchestrator.scenario.ScenarioRunner
import dev.blockwright.orchestrator.scenario.ScreenshotStep
import java.io.PrintStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking

/**
 * `blockwright run`: loads and validates the scenario before anything starts (invalid: exit 2, no client), then runs it
 * against the API of this process. Exit codes: 0 passed, 1 failed, 2 invalid or usage, 3 error. The API, and so the
 * client, is closed on every path including a stop of the JVM.
 */
class RunCommand(
    private val options: RunOptions,
    private val out: PrintStream,
    private val err: PrintStream,
    private val startApi: (RunOptions) -> ApiServer = ::localApi,
) {
    private val resources = ReverseCloser { err.println("blockwright: $it") }

    fun run(): Int {
        val scenario = try {
            ScenarioLoader.load(options.file, ScenarioLoadOptions(server = options.server))
        } catch (e: ScenarioInvalidException) {
            e.problems.forEach { err.println("blockwright: ${it.path}: ${it.message}") }
            return EXIT_INVALID
        }
        if (options.reportDir == null && scenario.steps.any { it is ScreenshotStep }) {
            err.println("blockwright: a screenshot step needs --report-dir")
            return EXIT_INVALID
        }
        val hook = Thread(resources::closeAll, "blockwright-shutdown")
        Runtime.getRuntime().addShutdownHook(hook)
        return try {
            val api = startApi(options).let(resources::add)
            val result = runBlocking {
                ScenarioRunner(api.sessions, api.events).run(scenario, target = options.server, artefacts = options.reportDir)
            }
            report(result)
            exitCode(result.status)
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

    private fun report(result: ScenarioResult) {
        out.println("scenario ${result.scenario}: ${result.status.name.lowercase()} (${result.findings.size} finding(s))")
        result.steps.filter { it.status != ResultStatus.PASSED && it.status != ResultStatus.SKIPPED }
            .forEach { err.println("blockwright: step ${it.index} ${it.kind}${on(it.client)}: ${it.status.name.lowercase()}${it.message?.let { m -> ": $m" }.orEmpty()}") }
        result.findings.forEach {
            val where = it.step?.let { step -> "at step $step" } ?: "before the first step"
            err.println("blockwright: ${it.detector}${on(it.client)}: ${it.cause} $where (event ${it.seq})")
        }
        result.error?.let { err.println("blockwright: $it") }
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

        private fun localApi(options: RunOptions): ApiServer {
            val agent = options.agentJar ?: InstalledAgent.path()
            check(Files.isRegularFile(agent)) { "the agent jar '$agent' does not exist; pass --agent-jar" }
            return LocalApi.start(LocalApiOptions(agent, BuildInfo.minecraftVersion))
        }
    }
}
