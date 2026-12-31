package dev.blockwright.orchestrator.scenario

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path
import javax.imageio.ImageIO

/**
 * A scenario `screenshot` step on a real snapshot client: the named PNG lands in the artefact directory and the result
 * lists it. Needs a display (on Linux `DISPLAY`, for example under `xvfb-run`) and runs only in `integrationTest` with
 * the user's `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class ScenarioScreenshotIntegrationTest {
    @Test
    fun aScreenshotStepWritesTheNamedImageOfWhatTheClientSees() {
        assumeFalse(
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY").isNullOrBlank(),
            "a snapshot client needs a display (run under xvfb-run)",
        )
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val resource = Path.of(javaClass.getResource("/scenario/integration/screenshot.yaml")!!.toURI())
        val artefacts = RealClients.artefacts.resolve("scenario-screenshot/report")
        RealClients.startServer("scenario-screenshot").use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("scenario-screenshot/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { api ->
                val target = ScenarioTarget("127.0.0.1", game.port)
                val scenario = ScenarioLoader.load(resource, ScenarioLoadOptions(server = target, managedServer = true))

                val result = runBlocking { ScenarioRunner(api.sessions, api.events).run(scenario, ProcessScenarioServer(game), target, artefacts) }

                assertEquals(ResultStatus.PASSED, result.status, result.toString())
                assertEquals(listOf("images/lobby.png"), result.images.map { it.file })
                val image = checkNotNull(ImageIO.read(artefacts.resolve("images/lobby.png").toFile())) { "the file is not an image" }
                assertEquals(640, image.width)
                assertEquals(360, image.height)
                val colours = (0 until image.height step 4).flatMap { y -> (0 until image.width step 4).map { x -> image.getRGB(x, y) } }.toSet()
                assertTrue(colours.size > 1, "the screenshot is one flat colour")
            }
        }
    }
}
