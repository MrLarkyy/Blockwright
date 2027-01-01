package dev.blockwright.orchestrator.scenario

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.orchestrator.pool.PoolConfig
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path

/**
 * A deliberately unstable scenario on real Paper with a real client: repeated three times it passes once. One client at
 * a time is allowed, so a run that started before the one before it had stopped would be refused. Runs only in
 * `integrationTest` with the user's `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class UnstableScenarioIntegrationTest {
    @Test
    fun aScenarioThatPassesOnceInThreeRunsIsUnstable() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val resource = Path.of(javaClass.getResource("/scenario/integration/unstable.yaml")!!.toURI())
        RealClients.startServer("unstable").use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("unstable/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, PoolConfig(maxClients = 1), onClose = transport::close).use { api ->
                val target = ScenarioTarget("127.0.0.1", game.port)
                val cases = ScenarioLoader.loadCases(resource, ScenarioLoadOptions(server = target))
                val options = BatchOptions(maxMemoryMiB = 4096, repeat = 3, maxClients = 1)

                val result = runBlocking { BatchRunner(ScenarioRunner(api.sessions, api.events), options, target = target).run(cases) }!!

                val test = result.tests.single()
                assertEquals(
                    listOf(ResultStatus.FAILED, ResultStatus.PASSED, ResultStatus.FAILED),
                    test.entries.map { it.status },
                    test.entries.toString(),
                )
                assertEquals(TestVerdict.UNSTABLE, test.verdict)
            }
        }
    }
}
