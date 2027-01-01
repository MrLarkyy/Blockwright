package dev.blockwright.orchestrator.scenario

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.orchestrator.session.EndReason
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path

/**
 * Two real clients on real Paper: one changes the other's game mode, and the other sees it after a `sync`. Runs only in
 * `integrationTest` with the user's `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class TwoClientScenarioIntegrationTest {
    @Test
    fun oneClientSeesWhatTheOtherDid() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val resource = Path.of(javaClass.getResource("/scenario/integration/two-clients.yaml")!!.toURI())
        RealClients.startServer("two-clients").use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("two-clients/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { api ->
                val target = ScenarioTarget("127.0.0.1", game.port)
                val scenario = ScenarioLoader.load(resource, ScenarioLoadOptions(server = target, managedServer = true))

                val result = runBlocking { ScenarioRunner(api.sessions, api.events).run(scenario, ProcessScenarioServer(game), target) }

                assertEquals(ResultStatus.PASSED, result.status, result.toString())
                val ends = result.clients.orEmpty().associate { it.name to api.sessions.get(it.session!!).endReason }
                assertEquals(mapOf("alice" to EndReason.RELEASED, "bob" to EndReason.RELEASED), ends, result.toString())
            }
        }
    }
}
