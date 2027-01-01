package dev.blockwright.orchestrator.scenario

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.api.PackHttpServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.UUID

/**
 * Every file of `examples/` passes against real Paper with real clients, on a server that offers an optional resource
 * pack and is not managed by the scenarios. Runs only in `integrationTest` with the user's
 * `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class ExampleScenariosIntegrationTest {
    @Test
    fun everyExamplePassesAgainstARealServer() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        PackHttpServer().use { packs ->
            val properties = mapOf(
                "resource-pack" to packs.url,
                "resource-pack-sha1" to packs.sha1,
                "resource-pack-id" to UUID.randomUUID().toString(),
                "require-resource-pack" to "false",
            )
            RealClients.startServer("examples", properties).use { game ->
                val transport = JdkHttpTransport(DownloadPolicy())
                val endpoint = AgentEndpoint()
                val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("examples/clients"))
                ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { api ->
                    val target = ScenarioTarget("127.0.0.1", game.port)
                    val cases = ExampleScenarios.files().flatMap { ScenarioLoader.loadCases(it, ScenarioLoadOptions(server = target)) }
                    val runner = BatchRunner(ScenarioRunner(api.sessions, api.events), BatchOptions(maxMemoryMiB = 4096), target = target)

                    val result = runBlocking { runner.run(cases) }!!

                    assertEquals(cases.map { it.title }, result.tests.map { it.title })
                    assertEquals(emptyList<TestResult>(), result.tests.filter { it.verdict != TestVerdict.STABLE })
                }
            }
        }
    }
}
