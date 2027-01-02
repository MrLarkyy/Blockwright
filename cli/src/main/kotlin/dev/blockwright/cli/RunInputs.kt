package dev.blockwright.cli

import dev.blockwright.orchestrator.scenario.RunAdmission
import dev.blockwright.orchestrator.scenario.ScenarioCase
import dev.blockwright.orchestrator.scenario.ScenarioInvalidException
import dev.blockwright.orchestrator.scenario.ScenarioLoadOptions
import dev.blockwright.orchestrator.scenario.ScenarioLoader
import dev.blockwright.orchestrator.scenario.ScenarioTarget
import dev.blockwright.orchestrator.scenario.ScreenshotStep
import dev.blockwright.serverrunner.PluginInstaller
import dev.blockwright.serverrunner.ServerRunnerException
import java.nio.file.Path

/** Everything a `run` can be refused for is found here, before any client starts. */
internal object RunInputs {
    private const val STAND_IN_PORT = 25565

    class Refused(val problems: List<String>) : Exception()

    /** The cases of every file in order, or [Refused] with all that is wrong. */
    fun load(options: RunOptions): List<ScenarioCase> {
        val problems = ArrayList<String>()
        try {
            PluginInstaller.check(options.plugins)
        } catch (e: ServerRunnerException) {
            problems += e.message.orEmpty()
        }
        // The port of a started server is only known once it runs; its target replaces this stand-in then.
        val loadOptions = if (options.paper == null) {
            ScenarioLoadOptions(server = options.server)
        } else {
            ScenarioLoadOptions(server = ScenarioTarget("127.0.0.1", STAND_IN_PORT), managedServer = true)
        }
        val files = options.files.mapNotNull { file ->
            try {
                file to ScenarioLoader.loadCases(file, loadOptions)
            } catch (e: ScenarioInvalidException) {
                e.problems.forEach { problems += prefix(options, file) + "${it.path}: ${it.message}" }
                null
            }
        }
        val names = HashSet<String>()
        files.forEach { (file, cases) ->
            val name = cases.first().scenario.name
            if (!names.add(name.lowercase())) problems += prefix(options, file) + "a second scenario is named $name"
            cases.mapNotNull { refusal(options, it) }.distinct().forEach { problems += prefix(options, file) + it }
        }
        if (problems.isNotEmpty()) throw Refused(problems)
        return files.flatMap { it.second }
    }

    private fun prefix(options: RunOptions, file: Path) = if (options.files.size > 1) "$file: " else ""

    private fun refusal(options: RunOptions, case: ScenarioCase): String? {
        val scenario = case.scenario
        val clients = RunAdmission.clientsOf(scenario).size
        val memory = RunAdmission.estimateMiB(scenario)
        val limit = options.maxMemoryMiB
        return when {
            options.reportDir == null && scenario.steps.any { it is ScreenshotStep } -> "a screenshot step needs --report-dir"
            clients > options.maxClients -> "${scenario.name} needs $clients clients, --max-clients is ${options.maxClients}"
            limit != null && memory > limit -> "${scenario.name} needs $memory MiB, --max-memory is $limit"
            else -> null
        }
    }
}
