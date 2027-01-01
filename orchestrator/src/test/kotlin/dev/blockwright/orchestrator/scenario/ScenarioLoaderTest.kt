package dev.blockwright.orchestrator.scenario

import dev.blockwright.protocol.message.CommandStatus
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ScenarioLoaderTest {
    private val managed = ScenarioLoadOptions(managedServer = true)

    private fun resource(name: String) = ScenarioLoaderTest::class.java.getResourceAsStream("/scenario/$name")!!.use { it.readBytes() }

    private fun doc(steps: String, head: String = "server: {host: 127.0.0.1, port: 25565}") =
        "scenario: 0\nname: t\n$head\nsteps:\n$steps\n"

    private fun invalid(yaml: String, options: ScenarioLoadOptions = managed): ScenarioInvalidException =
        assertThrows<ScenarioInvalidException> { ScenarioLoader.load(yaml.toByteArray(), options) }

    private fun ScenarioInvalidException.has(path: String, part: String = "") =
        assertTrue(problems.any { (it.path == path || it.path.startsWith("$path/")) && part in it.message }, "no problem at $path containing '$part' in $problems")

    @Test
    fun `the valid example loads`() {
        val scenario = ScenarioLoader.load(resource("valid/loading-screen.yaml"), managed)
        assertEquals("loading-screen", scenario.name)
        assertEquals(ScenarioTarget("127.0.0.1", 25565), scenario.server)
        assertEquals(300, scenario.timeoutSeconds)
        val console = assertInstanceOf(ConsoleStep::class.java, scenario.steps[0])
        assertEquals("OK", console.expect)
        val waitFor = assertInstanceOf(WaitForStep::class.java, scenario.steps[1])
        assertEquals(mapOf("cause" to "reconnect"), waitFor.where)
        assertEquals(60, waitFor.timeoutSeconds)
    }

    @Test
    fun `every step kind loads with its fields`() {
        val steps = ScenarioLoader.load(resource("valid/all-steps.yaml"), ScenarioLoadOptions(server = ScenarioTarget("h", 1), managedServer = true)).steps
        assertEquals(
            listOf("command", "chat", "suggest", "move_to", "look_at", "console", "op", "op", "wait", "wait", "wait_for", "expect_player", "expect_screen", "expect_screen", "screenshot"),
            steps.map { it.kind },
        )
        assertEquals(CommandStep("gamemode creative", 40, CommandStatus.OK), steps[0])
        assertEquals(MoveToStep(1.0, 64.0, -3.5, 1.0, 100), steps[3])
        assertEquals(SuggestStep("gamemode ", SuggestExpect("creative")), steps[2])
        assertEquals(WaitStep(seconds = 5), steps[9])
        assertEquals(ExpectPlayerStep("creative", "minecraft:overworld", NearPoint(0.0, 64.0, 0.0, 5.0)), steps[11])
    }

    @Test
    fun `defaults apply when the file is silent`() {
        val scenario = ScenarioLoader.load(doc("  - wait: {ticks: 1}").toByteArray())
        assertEquals(ScenarioClient(), scenario.client)
        assertEquals("offline", scenario.client.identity.type)
        assertEquals("bot", scenario.client.identity.pool)
        assertTrue(scenario.detectors.loadingScreen)
    }

    @Test
    fun `an unknown step key is rejected with its path`() {
        invalid(doc("  - wait: {ticks: 1}\n  - teleport: {x: 1}")).has("/steps/1")
    }

    @Test
    fun `an unknown field in a step is rejected with its path`() {
        invalid(doc("  - chat: {message: hi, extra: 1}")).has("/steps/0/chat")
    }

    @Test
    fun `two keys in one step are rejected`() {
        invalid(doc("  - chat: {message: hi}\n    wait: {ticks: 1}")).has("/steps/0")
    }

    @Test
    fun `a missing scenario key is rejected`() {
        invalid("name: t\nserver: {host: h, port: 1}\nsteps:\n  - wait: {ticks: 1}\n").has("/", "scenario")
    }

    @Test
    fun `scenario 1 is rejected`() {
        invalid("scenario: 1\nname: t\nserver: {host: h, port: 1}\nsteps:\n  - wait: {ticks: 1}\n").has("/scenario")
    }

    @Test
    fun `a port out of range is rejected`() {
        invalid(doc("  - wait: {ticks: 1}", "server: {host: h, port: 70000}")).has("/server/port")
        invalid(doc("  - wait: {ticks: 1}", "server: {host: h, port: 0}")).has("/server/port")
    }

    @Test
    fun `ticks out of range are rejected`() {
        invalid(doc("  - wait: {ticks: 0}")).has("/steps/0/wait/ticks")
        invalid(doc("  - wait: {ticks: 12001}")).has("/steps/0/wait/ticks")
        invalid(doc("  - wait: {seconds: 601}")).has("/steps/0/wait/seconds")
    }

    @Test
    fun `wait needs exactly one of ticks and seconds`() {
        invalid(doc("  - wait: {}")).has("/steps/0/wait")
        invalid(doc("  - wait: {ticks: 1, seconds: 1}")).has("/steps/0/wait")
    }

    @Test
    fun `step bounds are enforced`() {
        invalid(doc("  - command: {command: \"/op me\"}")).has("/steps/0/command/command")
        invalid(doc("  - command: {command: x, feedbackTicks: 201}")).has("/steps/0/command/feedbackTicks")
        invalid(doc("  - command: {command: x, expect: maybe}")).has("/steps/0/command/expect")
        invalid(doc("  - move_to: {x: 30000001, y: 0, z: 0}")).has("/steps/0/move_to/x")
        invalid(doc("  - move_to: {x: 0, y: 0, z: 0, tolerance: 0.01}")).has("/steps/0/move_to/tolerance")
        invalid(doc("  - move_to: {x: 0, y: 0, z: 0, timeoutTicks: 12001}")).has("/steps/0/move_to/timeoutTicks")
        invalid(doc("  - op: {name: \"a b\"}")).has("/steps/0/op/name")
        invalid(doc("  - console: {command: say, expect: BAD}")).has("/steps/0/console/expect")
        invalid(doc("  - expect_player: {}")).has("/steps/0/expect_player")
        invalid(doc("  - expect_screen: {}")).has("/steps/0/expect_screen")
        invalid(doc("  - wait_for: {event: nope}")).has("/steps/0/wait_for/event")
        invalid(doc("  - wait_for: {event: joined, where: {color: red}}")).has("/steps/0/wait_for/where")
        invalid(doc("  - wait_for: {event: joined, timeoutSeconds: 601}")).has("/steps/0/wait_for/timeoutSeconds")
    }

    @Test
    fun `an empty or too long step list is rejected`() {
        invalid("scenario: 0\nname: t\nserver: {host: h, port: 1}\nsteps: []\n").has("/steps")
        invalid(doc((1..201).joinToString("\n") { "  - wait: {ticks: 1}" })).has("/steps")
    }

    @Test
    fun `an unknown placeholder is rejected with its path`() {
        invalid(doc("  - chat: {message: \"go \${nope}\"}")).has("/steps/0/chat/message", "nope")
        invalid(doc("  - wait_for: {event: joined, where: {player: \"\${server.pass}\"}}")).has("/steps/0/wait_for/where/player", "server.pass")
        invalid(doc("  - chat: {message: \"go \${player\"}")).has("/steps/0/chat/message", "unterminated")
    }

    @Test
    fun `the known placeholders pass`() {
        ScenarioLoader.load(doc("  - chat: {message: \"\${server.host}:\${server.port} \${player}\"}").toByteArray())
        assertEquals("h:1 p", Placeholders.substitute("\${server.host}:\${server.port} \${player}", "h", 1, "p"))
    }

    @Test
    fun `a duplicate key is rejected`() {
        val e = invalid("scenario: 0\nname: a\nname: b\nserver: {host: h, port: 1}\nsteps:\n  - wait: {ticks: 1}\n")
        assertTrue("name" in e.problems.single().message, e.message)
    }

    @Test
    fun `an alias bomb is rejected fast`() {
        val levels = (1..9).joinToString("\n") { level ->
            val items = if (level == 1) "[x, x, x, x, x, x, x, x, x]" else "[${(1..9).joinToString(", ") { "*${"abcdefghi"[level - 2]}" }}]"
            "${"abcdefghi"[level - 1]}: &${"abcdefghi"[level - 1]} $items"
        }
        val yaml = "scenario: 0\nname: t\nserver: {host: h, port: 1}\n$levels\nsteps:\n  - wait: {ticks: 1}\n"
        assertTimeoutPreemptively(Duration.ofSeconds(5)) { invalid(yaml) }
    }

    @Test
    fun `a file over 256 KiB is rejected`() {
        val big = doc("  - wait: {ticks: 1}") + "# " + "x".repeat(ScenarioLoader.MAX_BYTES) + "\n"
        invalid(big).has("/", "KiB")
    }

    @Test
    fun `a large file on disk is rejected before it is read`(@TempDir dir: Path) {
        val file = dir.resolve("big.yaml")
        Files.write(file, ByteArray(ScenarioLoader.MAX_BYTES + 1) { '#'.code.toByte() })
        assertThrows<ScenarioInvalidException> { ScenarioLoader.load(file) }.has("/", "KiB")
    }

    @Test
    fun `a file that is not UTF-8 is rejected`() {
        val e = assertThrows<ScenarioInvalidException> { ScenarioLoader.load(byteArrayOf(0x73, 0x3a, 0x20, 0xff.toByte(), 0xfe.toByte()), managed) }
        e.has("/", "UTF-8")
    }

    @Test
    fun `a java type tag is rejected and nothing is built`() {
        val yaml = doc("  - wait: {ticks: 1}", "server: !!javax.script.ScriptEngineManager [!!java.net.URLClassLoader [[!!java.net.URL [\"http://127.0.0.1:1/\"]]]]")
        invalid(yaml)
    }

    @Test
    fun `an application tag is rejected`() {
        invalid(doc("  - !!binary wait: {ticks: 1}"))
    }

    @Test
    fun `more than one document is rejected`() {
        invalid(doc("  - wait: {ticks: 1}") + "---\nscenario: 0\n")
    }

    @Test
    fun `an empty file and a list are rejected`() {
        invalid("")
        invalid("- a\n- b\n").has("/")
    }

    @Test
    fun `non text keys are rejected`() {
        invalid(doc("  - wait: {ticks: 1}", "server: {host: h, port: 1}\n1: x"))
    }

    @Test
    fun `deep nesting is rejected without crashing`() {
        val yaml = doc("  - wait: {ticks: 1}") + "deep: " + "[".repeat(100_000) + "]".repeat(100_000) + "\n"
        assertTimeoutPreemptively(Duration.ofSeconds(10)) { invalid(yaml) }
    }

    @Test
    fun `console and op need a managed server`() {
        val none = ScenarioLoadOptions()
        invalid(doc("  - console: {command: say hi}"), none).has("/steps/0/console", "managed server")
        invalid(doc("  - op: {}"), none).has("/steps/0/op", "managed server")
        ScenarioLoader.load(doc("  - wait: {ticks: 1}").toByteArray(), none)
    }

    @Test
    fun `a server is required from the file or the run`() {
        val yaml = "scenario: 0\nname: t\nsteps:\n  - wait: {ticks: 1}\n"
        invalid(yaml).has("/server")
        val scenario = ScenarioLoader.load(yaml.toByteArray(), ScenarioLoadOptions(server = ScenarioTarget("h", 2)))
        assertNull(scenario.server)
    }

    @Test
    fun `a console command over 1334 bytes is rejected`() {
        val command = "é".repeat(668)
        invalid(doc("  - console: {command: \"$command\"}")).has("/steps/0/console/command", "1334")
    }

    @Test
    fun `a missing file is invalid`(@TempDir dir: Path) {
        assertThrows<ScenarioInvalidException> { ScenarioLoader.load(dir.resolve("nope.yaml")) }
    }

    @Test
    fun `a directory is invalid with a problem at the root, not an io exception`(@TempDir dir: Path) {
        val failure = assertThrows<ScenarioInvalidException> { ScenarioLoader.load(dir) }

        assertEquals("/", failure.problems.single().path)
        assertTrue(failure.problems.single().message.contains("not a file"), failure.message)
    }
}
