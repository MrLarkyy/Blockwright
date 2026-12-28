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
import java.awt.Rectangle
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
 * What a screenshot view draws over the world, read from the pixels: the HUD parts, the tab list, a chest menu, the
 * tooltip of one slot and the GUI scale. Every element is set up by server commands in a colour the flat world does not
 * have. The images stay in `build/blockwright-artifacts/snapshot-hud`. Needs a display and the user's
 * `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class SnapshotScreenshotHudIntegrationTest {
    private class Screen(private val image: BufferedImage, private val scale: Int) {
        val width = image.width / scale
        val height = image.height / scale

        /** Pixels of [colour] inside [area], which is given in scaled GUI pixels. */
        fun count(colour: Color, area: Rectangle): Int = pixels(area).count { near(it, colour) }

        /** Image pixels that differ between this and [other] inside [area]. */
        fun differing(other: Screen, area: Rectangle): Int =
            pixels(area).zip(other.pixels(area)).count { (mine, theirs) -> !near(mine, theirs) }

        /**
         * The longest unbroken horizontal run of [colour] in image pixels: a menu panel is one wide surface, while the
         * chest block and distant mobs behind it have only scattered pixels of its grey.
         */
        fun widestRun(colour: Color): Int = (0 until image.height).maxOf { y ->
            var run = 0
            (0 until image.width).maxOf { x ->
                run = if (near(Color(image.getRGB(x, y)), colour)) run + 1 else 0
                run
            }
        }

        private fun pixels(area: Rectangle): Sequence<Color> {
            val bounds = Rectangle(area.x * scale, area.y * scale, area.width * scale, area.height * scale)
                .intersection(Rectangle(image.width, image.height))
            return (bounds.y until bounds.y + bounds.height).asSequence()
                .flatMap { y -> (bounds.x until bounds.x + bounds.width).asSequence().map { x -> Color(image.getRGB(x, y)) } }
        }

        private fun near(a: Color, b: Color): Boolean =
            abs(a.red - b.red) <= TOLERANCE && abs(a.green - b.green) <= TOLERANCE && abs(a.blue - b.blue) <= TOLERANCE
    }

    @Test
    fun aScreenshotViewDrawsTheHudTheTabListTheMenuAndTheTooltipItAsksFor() {
        assumeFalse(
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY").isNullOrBlank(),
            "a snapshot client needs a display (run under xvfb-run)",
        )
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val kept = RealClients.artefacts.resolve("snapshot-hud").also(Files::createDirectories)
        val clients = Files.createTempDirectory(kept, "clients-")
        RealClients.startServer("snapshot-hud").use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, clients)
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val api = IntegrationApi(server)
                val id = checkNotNull(api.create("""{"server":{"host":"127.0.0.1","port":${game.port}},"username":"$USER","profile":"snapshot"}""").str("id"))
                api.awaitReady(id)
                showHud(game)
                openChest(game, api, id)

                val plain = shot(api, id, kept, "default", "")
                // the client's own "chat cannot be verified" toast covers the top of the HUD; it leaves on wall time, once frames are drawn
                val hud = shotUntil({ hudElements(it).all { (_, colour, area) -> it.count(colour, area) > TEXT_PIXELS } }) {
                    // the action bar lasts 60 ticks, so it is sent right before the shot
                    game.run("title $USER actionbar {text:\"MMMMMMMM\",color:\"#00ffff\"}")
                    shot(api, id, kept, "hud", "&hud=true&screen=false&guiScale=2")
                }
                val bare = shot(api, id, kept, "bare", "&screen=false&guiScale=2")
                val tabs = shot(api, id, kept, "tablist", "&hud=true&tabList=true&screen=false&guiScale=2")
                val menu = shot(api, id, kept, "menu", "&guiScale=2")
                val again = shot(api, id, kept, "menu-again", "&guiScale=2")
                val tooltip = shot(api, id, kept, "tooltip", "&guiScale=2&tooltipSlot=$TOOLTIP_SLOT")
                val small = shot(api, id, kept, "menu-scale1", "&guiScale=1", scale = 1)
                // an empty slot: refused once the whole view is already set up, and everything has to be put back
                val empty = api.screenshot(id, "width=$WIDTH&height=$HEIGHT&hud=true&tabList=true&guiScale=1&tooltipSlot=0")
                val restored = shot(api, id, kept, "menu-after-refusal", "")

                val w = hud.width
                val h = hud.height
                val hotbarSlot = Rectangle(w / 2 - 88, h - 19, 16, 16)
                val tabArea = Rectangle(w / 4, 0, w / 2, 40)
                for ((element, colour, area) in hudElements(hud)) {
                    assertTrue(hud.count(colour, area) > TEXT_PIXELS, "no $element in the HUD shot")
                    assertEquals(0, bare.count(colour, area), "$element drawn without hud=true")
                }
                assertTrue(hud.differing(bare, hotbarSlot) > ITEM_PIXELS, "no hotbar item in the HUD shot")
                assertTrue(tabs.count(TAB_NAME, tabArea) > TAB_PIXELS, "no tab list with tabList=true")
                assertEquals(0, hud.count(TAB_NAME, tabArea), "tab list drawn without tabList=true")

                val menuRun = menu.widestRun(PANEL)
                assertTrue(menuRun in 2 * 160..2 * 176, "no chest menu at gui scale 2, widest panel run $menuRun px")
                assertTrue(plain.widestRun(PANEL) >= 2 * 160, "the default shot does not show the open chest")
                assertEquals(0, plain.count(TITLE, Rectangle(plain.width, plain.height)), "the default shot shows the HUD")
                assertTrue(bare.widestRun(PANEL) < 100, "the menu is drawn with screen=false, widest panel run ${bare.widestRun(PANEL)} px")
                assertEquals(menuRun, again.widestRun(PANEL), "the same request gave another layout")
                assertTrue(small.widestRun(PANEL) in 160..176, "gui scale 1 widest panel run ${small.widestRun(PANEL)} px")

                assertEquals(409, empty.statusCode(), String(empty.body()))
                assertTrue("no_tooltip" in String(empty.body()), String(empty.body()))
                val panel = Rectangle(w / 2 - 88, h / 2 - 83, 176, 166)
                assertTrue(restored.differing(menu, panel) < panel.width * panel.height * 4 / 100, "the menu is not as before the refusal")
                for (colour in listOf(TITLE, BOSS_BAR, SIDEBAR)) {
                    assertEquals(0, restored.count(colour, Rectangle(restored.width, restored.height)), "the HUD stayed on after the refusal")
                }

                val whole = Rectangle(menu.width, menu.height)
                assertEquals(0, menu.count(TITLE, whole), "tooltip text drawn without tooltipSlot")
                assertTrue(tooltip.count(TITLE, whole) > TEXT_PIXELS, "no tooltip of slot $TOOLTIP_SLOT")

                assertEquals(202, api.call("DELETE", "/v0/sessions/$id").statusCode())
            }
        }
    }

    private fun hudElements(screen: Screen): List<Triple<String, Color, Rectangle>> {
        val w = screen.width
        val h = screen.height
        return listOf(
            Triple("title", TITLE, Rectangle(0, h / 2 - 45, w, 45)),
            Triple("action bar", ACTION_BAR, Rectangle(0, h - 78, w, 20)),
            Triple("boss bar", BOSS_BAR, Rectangle(w / 4, 0, w / 2, 20)),
            Triple("sidebar", SIDEBAR, Rectangle(w * 2 / 3, h / 4, w - w * 2 / 3, h / 2)),
        )
    }

    /** Shoots again until [ready]; past the deadline the last image goes to the assertions, which name what it lacks. */
    private fun shotUntil(ready: (Screen) -> Boolean, shoot: () -> Screen): Screen {
        val started = TimeSource.Monotonic.markNow()
        var image = shoot()
        while (!ready(image) && started.elapsedNow() < HUD_TIMEOUT) image = shoot()
        return image
    }

    private fun ServerProcess.run(command: String) {
        val result = console(command)
        assertEquals(ConsoleStatus.OK, result.status, "$command: ${result.output}")
    }

    private fun showHud(game: ServerProcess) {
        game.run("item replace entity $USER hotbar.0 with minecraft:redstone_block 5")
        game.run("title $USER times 0 72000 0")
        game.run("title $USER title {text:\"MMMM\",color:\"#ff00ff\"}")
        game.run("bossbar add bw:bar {text:\"MMMMMMMM\",color:\"#ff8000\"}")
        game.run("bossbar set bw:bar value 100")
        game.run("bossbar set bw:bar players $USER")
        game.run("scoreboard objectives add bwo dummy {text:\"MMMMMMMM\",color:\"#00ff00\"}")
        game.run("scoreboard objectives setdisplay sidebar bwo")
        game.run("scoreboard players set bw_line bwo 7")
        game.run("team add bwt")
        game.run("team modify bwt color yellow")
        game.run("team join bwt $USER")
    }

    /** A chest two blocks in front of the player, filled by commands and opened by the player. */
    private fun openChest(game: ServerProcess, api: IntegrationApi, id: String) {
        val player = api.json("/v0/sessions/$id/state/player")
        val (x, y, z) = listOf("x", "y", "z").map { floor(checkNotNull(player.str(it)).toDouble()).toInt() }
        val chest = "$x $y ${z + 2}"
        game.run("setblock $chest minecraft:chest[facing=north]")
        game.run("item replace block $chest container.$TOOLTIP_SLOT with minecraft:diamond_block[custom_name={text:\"MMMMMMMM\",color:\"#ff00ff\"}]")
        val started = TimeSource.Monotonic.markNow()
        while (api.json("/v0/sessions/$id/state/screen").str("screen") == null) {
            check(started.elapsedNow() < RealClients.JOIN_TIMEOUT) { "the chest did not open" }
            api.call("POST", "/v0/sessions/$id/actions/look-at", """{"x":${x + 0.5},"y":${y + 0.5},"z":${z + 2.5}}""")
            api.call("POST", "/v0/sessions/$id/actions/use")
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun shot(api: IntegrationApi, id: String, kept: Path, name: String, view: String, scale: Int = 2): Screen {
        val response = api.screenshot(id, "width=$WIDTH&height=$HEIGHT$view")
        assertEquals(200, response.statusCode(), String(response.body()))
        Files.write(kept.resolve("$name.png"), response.body())
        // the default scale is the client's own, which is 2 at this size
        return Screen(checkNotNull(ImageIO.read(ByteArrayInputStream(response.body()))) { "$name is not an image" }, scale)
    }

    private companion object {
        const val USER = "bw_hud"
        const val WIDTH = 854
        const val HEIGHT = 480
        const val TOOLTIP_SLOT = 13
        const val TOLERANCE = 12
        // a whole word of eight letters; a word half covered by something else stays below
        const val TEXT_PIXELS = 300
        const val TAB_PIXELS = 80
        const val ITEM_PIXELS = 100
        const val POLL_MILLIS = 500L
        val HUD_TIMEOUT = 60.seconds

        val TITLE = Color(0xff00ff)
        val ACTION_BAR = Color(0x00ffff)
        val BOSS_BAR = Color(0xff8000)
        val SIDEBAR = Color(0x00ff00)
        val TAB_NAME = Color(0xffff55)
        val PANEL = Color(198, 198, 198)
    }
}
