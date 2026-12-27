package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.awt.Color
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A snapshot client over the HTTP API: a 640x360 screenshot decodes and has more than one colour, an idle client renders
 * no frames, and a second shot renders only its own frames and is faster than the first (which reloads the render
 * assets). The client then stops without crashing. Needs a display (on Linux `DISPLAY`, for example under `xvfb-run`) and, like every real-client test, runs only in
 * `integrationTest` with the user's `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class SnapshotScreenshotIntegrationTest {
    private val http = HttpClient.newHttpClient()

    private class Shot(val response: HttpResponse<ByteArray>, val took: Duration) {
        val frames get() = header("Blockwright-Frames")
        val framesTotal get() = header("Blockwright-Frames-Total")
        private fun header(name: String): Long = response.headers().firstValue(name).orElseThrow().toLong()
    }

    private fun shot(server: ApiServer, id: String): Shot {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}/v0/sessions/$id/screenshot?width=$WIDTH&height=$HEIGHT"))
            .header("Authorization", "Bearer ${server.token.reveal()}")
            .timeout(java.time.Duration.ofSeconds(SHOT_TIMEOUT_SECONDS))
            .GET()
            .build()
        val mark = TimeSource.Monotonic.markNow()
        val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        return Shot(response, mark.elapsedNow()).also { assertEquals(200, response.statusCode(), String(response.body())) }
    }

    @Test
    fun aSnapshotClientTakesDecodableShotsAndRendersNothingBetweenThem() {
        assumeFalse(
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY").isNullOrBlank(),
            "a snapshot client needs a display (run under xvfb-run)",
        )
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val kept = RealClients.artefacts.resolve("snapshot-shot").also(Files::createDirectories)
        val clients = Files.createTempDirectory(kept, "clients-")
        RealClients.startServer("snapshot-shot").use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, clients)
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val api = IntegrationApi(server)
                val id = checkNotNull(api.create("""{"server":{"host":"127.0.0.1","port":${game.port}},"username":"$USER","profile":"snapshot"}""").str("id"))
                api.awaitReady(id)

                val first = shot(server, id)
                assertEquals("image/png", first.response.headers().firstValue("Content-Type").orElse(null))
                Files.write(kept.resolve("first.png"), first.response.body())
                val image = checkNotNull(ImageIO.read(ByteArrayInputStream(first.response.body()))) { "the first shot is not an image" }
                assertEquals(WIDTH, image.width)
                assertEquals(HEIGHT, image.height)
                val colours = (0 until image.height step 4).flatMap { y -> (0 until image.width step 4).map { x -> image.getRGB(x, y) } }.toSet()
                assertTrue(colours.size > 1, "the first shot is one flat colour")
                // a level view over the flat world: the lower part is grass, which sky and clouds never pass for
                val ground = Color(image.getRGB(WIDTH / 2, HEIGHT * 7 / 8))
                assertTrue(ground.green > ground.blue, "the first shot has no ground, the world was not meshed: $ground")

                Thread.sleep(IDLE.inWholeMilliseconds)

                val second = shot(server, id)
                assertEquals(first.framesTotal, second.framesTotal - second.frames, "frames were rendered while the client was idle")
                Files.write(kept.resolve("second.png"), second.response.body())
                assertTrue(second.took < first.took, "the second shot (${second.took}) was not faster than the first (${first.took})")
            }
        }
        // closing the server stopped the client, so its console holds the whole shutdown
        val console = Files.walk(clients).use { paths -> paths.filter { it.fileName.toString() == "console.log" }.toList() }.single()
        val shutdown = Files.readString(console)
        assertTrue("state=stopping" in shutdown, "the client did not stop on request")
        assertFalse("Shutdown failure" in shutdown || "Crash Report" in shutdown, "the client crashed at shutdown, see $console")
    }

    private companion object {
        const val USER = "bw_snap"
        const val WIDTH = 640
        const val HEIGHT = 360
        const val SHOT_TIMEOUT_SECONDS = 150L
        val IDLE = 5.seconds
    }
}
