package dev.blockwright.orchestrator.scenario

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.orchestrator.session.EndReason
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * The loading-screen detector against real Paper and a real client: a dimension change is a loading screen but not a
 * finding, a transfer to the same server is a reconnect and is one finding, and the session survives the transfer. Runs
 * only in `integrationTest` with the user's `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class LoadingScreenScenarioIntegrationTest {
    private fun resource(name: String): Path = Path.of(javaClass.getResource("/scenario/integration/$name")!!.toURI())

    private fun run(name: String, check: (ScenarioResult, ApiServer) -> Unit) {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        RealClients.startServer("loading-screen-$name", mapOf("accepts-transfers" to "true")).use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("loading-screen-$name/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { api ->
                val target = ScenarioTarget("127.0.0.1", game.port)
                val scenario = ScenarioLoader.load(resource("$name.yaml"), ScenarioLoadOptions(server = target, managedServer = true))
                val result = runBlocking { ScenarioRunner(api.sessions, api.events).run(scenario, ProcessScenarioServer(game), target) }
                check(result, api)
            }
        }
    }

    @Test
    fun aDimensionChangeIsNotAFinding() = run("dimension-change") { result, api ->
        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertTrue(result.findings.isEmpty(), result.findings.toString())
        assertEquals(EndReason.RELEASED, api.sessions.get(result.session!!).endReason)
    }

    @Test
    fun aTransferIsOneReconnectFindingAndTheSessionSurvivesIt() = run("reconnect") { result, api ->
        assertEquals(ResultStatus.FAILED, result.status, result.toString())
        val finding = result.findings.single()
        assertEquals("reconnect", finding.cause)
        assertEquals(listOf(ResultStatus.PASSED, ResultStatus.PASSED, ResultStatus.PASSED, ResultStatus.PASSED), result.steps.map { it.status }, result.toString())
        assertEquals(EndReason.RELEASED, api.sessions.get(result.session!!).endReason)

        val junit = JUnitXml.render(result)
        assertTrue(junit.contains("<testcase classname=\"reconnect\" name=\"detector loading_screen\""), junit)
        assertTrue(junit.contains("<failure"), junit)
        val dir = Files.createTempDirectory("blockwright-reports")
        try {
            assertEquals(2, ScenarioReports.write(result, dir).size)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
