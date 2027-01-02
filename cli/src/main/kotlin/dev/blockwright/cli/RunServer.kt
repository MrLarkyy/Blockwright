package dev.blockwright.cli

import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.orchestrator.scenario.ProcessScenarioServer
import dev.blockwright.orchestrator.scenario.ScenarioServer
import dev.blockwright.orchestrator.scenario.ScenarioTarget
import dev.blockwright.serverrunner.PaperServerRunner
import dev.blockwright.serverrunner.ServerRunConfig
import java.nio.file.Path

/** The server of one run: where the clients join and what the scenario's `console` and `op` steps drive. */
class RunServer(
    val target: ScenarioTarget,
    val scenarioServer: ScenarioServer,
    private val onClose: () -> Unit,
) : AutoCloseable {
    override fun close() = onClose()

    companion object {
        /** A throwaway Paper server with the plugins under test; returns once it is ready. */
        fun paper(options: RunOptions, logDirectory: Path, report: (String) -> Unit): RunServer {
            val config = ServerRunConfig(
                version = checkNotNull(options.paper),
                plugins = options.plugins,
                cacheRoot = CacheLayout.defaultRoot(),
                artifactDir = logDirectory,
                acceptEula = options.acceptEula,
            )
            val process = PaperServerRunner().start(config)
            return RunServer(ScenarioTarget("127.0.0.1", process.port), ProcessScenarioServer(process)) {
                val result = process.stop()
                if (result.runDirKept) report("the server's run directory could not be removed, the next start removes it: ${result.runDir}")
            }
        }
    }
}
