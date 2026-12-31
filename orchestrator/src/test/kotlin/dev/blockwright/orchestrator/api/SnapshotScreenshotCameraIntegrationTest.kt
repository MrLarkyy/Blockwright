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
import kotlin.math.floor
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The free camera against a real client: seen from the front, the side and above the player's own armour and held block
 * are drawn, the player keeps position and view angles, the first-person image is the same afterwards, and a camera in an
 * unloaded chunk or inside stone is refused. The images stay in `build/blockwright-artifacts/snapshot-camera`. Needs a
 * display and the user's `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class SnapshotScreenshotCameraIntegrationTest {
    @Test
    fun aCameraShowsThePlayersBodyWithoutMovingOrTurningThePlayer() {
        assumeFalse(
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY").isNullOrBlank(),
            "a snapshot client needs a display (run under xvfb-run)",
        )
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val kept = RealClients.artefacts.resolve("snapshot-camera").also(Files::createDirectories)
        val clients = Files.createTempDirectory(kept, "clients-")
        RealClients.startServer("snapshot-camera").use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, clients)
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val api = IntegrationApi(server)
                val id = checkNotNull(api.create("""{"server":{"host":"127.0.0.1","port":${game.port}},"username":"$USER","profile":"snapshot"}""").str("id"))
                api.awaitReady(id)
                val before = pose(api, id)
                val (x, y, z) = before.take(3).map { floor(it.toDouble()).toInt() }
                val yaw = before[3].toDouble()
                dress(game)
                game.run("setblock $x ${y + 1} ${z - STONE_BEHIND} minecraft:stone")

                // the first shot reloads the render assets and may be taken before the server has sent every chunk
                shot(api, id, kept, "warm-up", "")
                val firstPerson = settledShot(api, id, kept)
                val front = shot(api, id, kept, "front", free(x = 0, y = 0, z = 3, yaw = yaw + 180, pitch = 0))
                val side = shot(api, id, kept, "side", free(x = 3, y = 0, z = 0, yaw = yaw - 90, pitch = 0))
                val above = shot(api, id, kept, "above", free(x = 0, y = 3, z = 0, yaw = yaw, pitch = 90))

                val unloaded = api.screenshot(id, "width=$WIDTH&height=$HEIGHT&camera[mode]=free&camera[x]=100000&camera[y]=$y&camera[z]=0")
                val buried = api.screenshot(
                    id,
                    "width=$WIDTH&height=$HEIGHT&camera[mode]=free&camera[x]=${x + 0.5}&camera[y]=${y + 1.5}&camera[z]=${z - STONE_BEHIND + 0.5}",
                )
                val afterwards = shot(api, id, kept, "first-person-afterwards", "")

                assertTrue(count(firstPerson, ::isArmour) < BODY_PIXELS, "the first-person shot already shows the body")
                assertTrue(count(front, ::isArmour) > BODY_PIXELS, "no body from the front")
                assertTrue(count(front, ::isHeld) > HELD_PIXELS, "no held item from the front")
                assertTrue(count(side, ::isArmour) > BODY_PIXELS, "no body from the side")
                assertTrue(count(side, ::isHeld) > HELD_PIXELS, "no held item from the side")
                assertTrue(count(above, ::isArmour) > BODY_PIXELS, "no body from above")
                assertEquals(409, unloaded.statusCode(), String(unloaded.body()))
                assertTrue("camera_unavailable" in String(unloaded.body()), String(unloaded.body()))
                assertEquals(409, buried.statusCode(), String(buried.body()))
                assertTrue("camera_unavailable" in String(buried.body()), String(buried.body()))
                assertEquals(before, pose(api, id), "the captures moved or turned the player")
                // only near ground: the sky has drifting clouds and the horizon depends on the far chunks
                val changed = differing(firstPerson, afterwards, HEIGHT * 2 / 3 until HEIGHT)
                assertTrue(changed < WIDTH * HEIGHT / 3 / 50, "the normal view was not restored, $changed pixels differ")

                assertEquals(202, api.call("DELETE", "/v0/sessions/$id").statusCode())
            }
        }
    }

    private fun ServerProcess.run(command: String) {
        val result = console(command)
        assertEquals(ConsoleStatus.OK, result.status, "$command: ${result.output}")
    }

    private fun dress(game: ServerProcess) {
        for (piece in listOf("head" to "leather_helmet", "chest" to "leather_chestplate", "legs" to "leather_leggings")) {
            game.run("item replace entity $USER armor.${piece.first} with minecraft:${piece.second}[dyed_color=16711935]")
        }
        game.run("item replace entity $USER weapon.mainhand with minecraft:red_concrete")
    }

    private fun pose(api: IntegrationApi, id: String): List<String> {
        val player = api.json("/v0/sessions/$id/state/player")
        return listOf("x", "y", "z", "yaw", "pitch").map { checkNotNull(player.str(it)) }
    }

    private fun free(x: Int, y: Int, z: Int, yaw: Double, pitch: Int): String =
        "&camera[mode]=free&camera[relative]=true&camera[x]=$x&camera[y]=$y&camera[z]=$z&camera[yaw]=$yaw&camera[pitch]=$pitch"

    private fun shot(api: IntegrationApi, id: String, kept: Path, name: String, camera: String): BufferedImage {
        val response = api.screenshot(id, "width=$WIDTH&height=$HEIGHT$camera")
        assertEquals(200, response.statusCode(), String(response.body()))
        println("$name: Blockwright-Complete=${response.headers().firstValue("Blockwright-Complete").orElse("absent")}")
        Files.write(kept.resolve("$name.png"), response.body())
        return checkNotNull(ImageIO.read(ByteArrayInputStream(response.body()))) { "$name is not an image" }
    }

    private fun count(image: BufferedImage, matches: (Color) -> Boolean): Int =
        (0 until image.height).sumOf { y -> (0 until image.width).count { x -> matches(Color(image.getRGB(x, y))) } }

    /** Magenta leather under any light: the flat world has nothing with that hue. */
    private fun isArmour(c: Color): Boolean = c.red > 60 && c.blue > 60 && c.green < c.red / 3 && c.green < c.blue / 3

    private fun isHeld(c: Color): Boolean = c.red > 50 && c.green < c.red * 2 / 5 && c.blue < c.red * 2 / 5

    /**
     * The first-person shot once the server's chunks are in: two shots in a row agree on the ground up to the horizon
     * (the middle row at pitch 0); the sky above it has drifting clouds.
     */
    private fun settledShot(api: IntegrationApi, id: String, kept: Path): BufferedImage {
        val horizon = HEIGHT / 2 until HEIGHT * 2 / 3
        val started = TimeSource.Monotonic.markNow()
        var previous = shot(api, id, kept, "first-person", "")
        while (true) {
            val next = shot(api, id, kept, "first-person", "")
            if (differing(previous, next, horizon) < WIDTH * horizon.count() / 100) return next
            check(started.elapsedNow() < SETTLE_TIMEOUT) { "the horizon did not settle" }
            previous = next
        }
    }

    private fun differing(a: BufferedImage, b: BufferedImage, rows: IntRange): Int =
        rows.sumOf { y ->
            (0 until a.width).count { x ->
                val one = Color(a.getRGB(x, y))
                val two = Color(b.getRGB(x, y))
                abs(one.red - two.red) + abs(one.green - two.green) + abs(one.blue - two.blue) > COLOUR_NOISE
            }
        }

    private companion object {
        const val USER = "bw_camera"
        const val WIDTH = 854
        const val HEIGHT = 480
        const val BODY_PIXELS = 300
        const val HELD_PIXELS = 50
        const val COLOUR_NOISE = 24
        const val STONE_BEHIND = 6
        val SETTLE_TIMEOUT = 60.seconds
    }
}
