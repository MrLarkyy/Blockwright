package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.serverrunner.ConsoleStatus
import dev.blockwright.serverrunner.ServerProcess
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The first screenshot of a fresh client against a real server: taken straight after the join, a `complete` image already
 * shows the whole scene and matches one taken 5 s later. Several clients, because the missing terrain showed only in some
 * runs. The images stay in `build/blockwright-artifacts/snapshot-first-shot`. Needs a display and the user's
 * `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class SnapshotFirstShotIntegrationTest {
    @Test
    fun theFirstCompleteScreenshotAfterTheJoinShowsTheWholeScene() {
        assumeFalse(
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY").isNullOrBlank(),
            "a snapshot client needs a display (run under xvfb-run)",
        )
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val kept = RealClients.artefacts.resolve("snapshot-first-shot").also(Files::createDirectories)
        val clients = Files.createTempDirectory(kept, "clients-")
        RealClients.startServer("snapshot-first-shot").use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, clients)
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val api = IntegrationApi(server)
                repeat(CLIENTS) { run ->
                    val user = "bw_first$run"
                    val id = checkNotNull(api.create("""{"server":{"host":"127.0.0.1","port":${game.port}},"username":"$user","profile":"snapshot"}""").str("id"))
                    api.awaitReady(id)
                    stage(game, user, build = run == 0)

                    val first = shot(api, id, kept, "$run-first", WIDE)
                    Thread.sleep(SECOND_SHOT_AFTER_MILLIS)
                    val later = shot(api, id, kept, "$run-later", WIDE)

                    assertSame(first, later, "client $run: the first shot differs from the one 5 s later")
                    assertTrue(count(first, ::isRedConcrete) > BLOCK_PIXELS, "client $run: no red concrete in the first shot")
                    assertTrue(count(first, ::isGold) > BLOCK_PIXELS, "client $run: no gold block in the first shot")
                    assertTrue(count(first, ::isChest) > BLOCK_PIXELS, "client $run: no chest in the first shot")

                    if (run == CLIENTS - 1) {
                        val other = "width=480&height=640&camera[mode]=first_person&camera[fov]=100"
                        assertSame(shot(api, id, kept, "fov", other), shot(api, id, kept, "fov-again", other), "another aspect and field of view")
                    }
                    assertEquals(202, api.call("DELETE", "/v0/sessions/$id").statusCode())
                }
            }
        }
    }

    /** The scene and the rules outlive a client, and the server refuses to set a rule to what it already is. */
    private fun stage(game: ServerProcess, user: String, build: Boolean) {
        // animals of the world generation walk through the pictures; the void takes them without loot (fails when there are none)
        game.console("tp @e[type=!minecraft:player] 0 -200 0")
        game.run("tp $user 0.5 -60 0.5 0 35")
        if (!build) return
        for (command in listOf("gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false", "time set noon", "weather clear")) {
            game.run(command)
        }
        game.run("setblock 0 -60 4 minecraft:red_concrete")
        game.run("setblock 2 -60 5 minecraft:gold_block")
        game.run("setblock -2 -60 5 minecraft:chest")
    }

    private fun ServerProcess.run(command: String) {
        val result = console(command)
        assertEquals(ConsoleStatus.OK, result.status, "$command: ${result.output}")
    }

    private fun shot(api: IntegrationApi, id: String, kept: Path, name: String, query: String): BufferedImage {
        val response = api.screenshot(id, query)
        assertEquals(200, response.statusCode(), String(response.body()))
        Files.write(kept.resolve("$name.png"), response.body())
        assertEquals("true", response.headers().firstValue("Blockwright-Complete").orElse("absent"), "$name is not complete")
        return checkNotNull(ImageIO.read(ByteArrayInputStream(response.body()))) { "$name is not an image" }
    }

    /** Below the top twelfth: there the ground is far enough for chunks still arriving to change it. */
    private fun assertSame(a: BufferedImage, b: BufferedImage, message: String) {
        val rows = a.height / 12 until a.height
        val changed = rows.sumOf { y ->
            (0 until a.width).count { x ->
                val one = Color(a.getRGB(x, y))
                val two = Color(b.getRGB(x, y))
                abs(one.red - two.red) + abs(one.green - two.green) + abs(one.blue - two.blue) > COLOUR_NOISE
            }
        }
        assertTrue(changed < a.width * a.height / 200, "$message, $changed pixels differ")
    }

    private fun count(image: BufferedImage, matches: (Color) -> Boolean): Int =
        (0 until image.height).sumOf { y -> (0 until image.width).count { x -> matches(Color(image.getRGB(x, y))) } }

    private fun isRedConcrete(c: Color): Boolean = c.red > 60 && c.green < c.red * 2 / 5 && c.blue < c.red * 2 / 5

    private fun isGold(c: Color): Boolean = c.red > 170 && c.green > c.red * 3 / 4 && c.blue < c.green * 3 / 5

    /** The brown of its planks: redder than grass, darker and less yellow than gold. */
    private fun isChest(c: Color): Boolean =
        c.red in 60..200 && c.green > c.red / 2 && c.green < c.red * 4 / 5 && c.blue < c.green * 2 / 3

    private companion object {
        const val CLIENTS = 4
        const val SECOND_SHOT_AFTER_MILLIS = 5_000L
        const val WIDE = "width=854&height=480"
        const val COLOUR_NOISE = 24
        const val BLOCK_PIXELS = 200
    }
}
