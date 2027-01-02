package dev.blockwright.cli

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * `run --paper` through an installed script, with a real Paper, a real client and [SamplePlugin]. The CLI gets its own
 * temp directory, so that everything it leaves behind is seen.
 */
@Tag("integration")
@EnabledIfSystemProperty(named = "blockwright.acceptEula", matches = "true")
class RunPaperIntegrationTest {
    private val install = Path.of(checkNotNull(System.getProperty("blockwright.install")) { "run through :cli:integrationTest" })
    private val version = checkNotNull(System.getProperty("blockwright.minecraftVersion"))
    private val windows = OS.current() == OS.WINDOWS

    @TempDir
    lateinit var directory: Path

    private val temp by lazy { Files.createDirectories(directory.resolve("tmp")) }
    private val tracked = mutableSetOf<ProcessHandle>()

    private class Cli(val process: Process, val output: Path)

    @AfterEach
    fun stopEverything() {
        tracked.forEach { it.destroyForcibly() }
        tracked.forEach { it.onExit().get(30, TimeUnit.SECONDS) }
    }

    private fun start(name: String, vararg steps: String): Cli {
        val work = Files.createDirectories(directory.resolve(name))
        val scenario = Files.writeString(
            work.resolve("$name.yaml"),
            """
            |scenario: 0
            |name: $name
            |server: {host: 127.0.0.1, port: 1}
            |client: {identity: {type: offline, name: bwsampler}, profile: logic}
            |timeoutSeconds: 900
            |steps:
            |${steps.joinToString("\n") { "  - $it" }}
            |
            """.trimMargin(),
        )
        val script = if (windows) listOf("cmd", "/c", install.resolve("bin/blockwright.bat").toString())
        else listOf(install.resolve("bin/blockwright").toString())
        val arguments = listOf("run", scenario.toString(), "--paper", version, "--plugin", SamplePlugin.build(work).toString(), "--accept-eula")
        val output = work.resolve("output.log")
        val builder = ProcessBuilder(script + arguments).redirectErrorStream(true).redirectOutput(output.toFile())
        builder.environment()["BLOCKWRIGHT_OPTS"] = "-Djava.io.tmpdir=$temp"
        // The bundled scripts ignore it; the plain ones would otherwise take whatever Java the machine names.
        builder.environment()["JAVA_HOME"] = System.getProperty("java.home")
        val process = builder.start()
        tracked += process.toHandle()
        return Cli(process, output)
    }

    /** Polls until [probe] answers, remembering every process the CLI has started on the way. */
    private fun <T : Any> await(cli: Cli, what: String, probe: () -> T?): T {
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(15)
        while (true) {
            cli.process.descendants().forEach { tracked += it }
            probe()?.let { return it }
            check(cli.process.isAlive && System.nanoTime() < deadline) { "no $what:\n${cli.output.readText()}" }
            cli.process.waitFor(200, TimeUnit.MILLISECONDS)
        }
    }

    private fun entries(prefix: String): List<Path> = temp.listDirectoryEntries().filter { it.name.startsWith(prefix) }

    private fun awaitServer(cli: Cli): ProcessHandle = await(cli, "server") {
        entries(RUN_DIRECTORY).firstNotNullOfOrNull { run ->
            val pid = runCatching { run.resolve("blockwright-owners").readText() }.getOrDefault("")
                .lines().firstOrNull { it.startsWith("server ") }?.split(' ')?.get(1)?.toLong()
            pid?.let { ProcessHandle.of(it).orElse(null) }
        }
    }.also { tracked += it }

    private fun awaitServerLine(cli: Cli, text: String) = await(cli, "server line '$text'") {
        entries(SERVER_LOGS).map { it.resolve("console.log") }
            .firstOrNull { Files.isRegularFile(it) && text in String(Files.readAllBytes(it)) }
    }

    private fun exitOf(cli: Cli): Int {
        await(cli, "end") { if (cli.process.isAlive) null else Unit }
        return cli.process.exitValue()
    }

    @Test
    fun `a scenario with op and console steps passes against the plugin under test`() {
        val cli = start(
            "passing",
            "{op: {}}",
            // A just-started server on a busy machine can take longer than the default window of 1 s to answer.
            "{command: {command: gamemode creative, feedbackTicks: 200, expect: ok}}",
            "{console: {command: scoreboard players set x bwsample 1, expect: OK}}",
        )
        val server = awaitServer(cli)

        assertEquals(0, exitOf(cli), cli.output.readText())
        assertFalse(server.isAlive, "the server survived the run")
        assertEquals(emptyList<Path>(), entries(RUN_DIRECTORY) + entries(SERVER_LOGS))
    }

    @Test
    fun `a failed expectation exits with 1 and leaves no server behind`() {
        val cli = start("failing", "{expect_player: {gameMode: adventure}}")
        val server = awaitServer(cli)

        assertEquals(1, exitOf(cli), cli.output.readText())
        assertFalse(server.isAlive, "the server survived the run")
        assertEquals(emptyList<Path>(), entries(RUN_DIRECTORY))
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    fun `a SIGTERM during a step leaves no process and no directory`() {
        val cli = start("stopped", "{console: {command: say bw-waiting}}", "{wait: {seconds: 600}}")
        val server = awaitServer(cli)
        awaitServerLine(cli, "bw-waiting")

        cli.process.destroy()

        assertTrue(cli.process.waitFor(2, TimeUnit.MINUTES), "the CLI did not stop: ${cli.output.readText()}")
        server.onExit().get(30, TimeUnit.SECONDS)
        tracked.forEach { it.onExit().get(30, TimeUnit.SECONDS) }
        assertEquals(emptyList<Path>(), entries(RUN_DIRECTORY) + entries(SERVER_LOGS))
    }

    @Test
    fun `the next run removes the server and directory of a hard-killed run`() {
        val killed = start("killed", "{console: {command: say bw-waiting}}", "{wait: {seconds: 600}}")
        val orphan = awaitServer(killed)
        awaitServerLine(killed, "bw-waiting")
        val abandoned = entries(RUN_DIRECTORY).single()
        // On Windows the started process is cmd; the CLI is its Java child.
        val jvm = if (!windows) killed.process.toHandle()
        else killed.process.children().filter { it.info().command().orElse("").endsWith("java.exe") }.findFirst().orElseThrow()
        jvm.destroyForcibly()
        jvm.onExit().get(30, TimeUnit.SECONDS)
        assertTrue(orphan.isAlive, "the server ended with the CLI, so this run proves nothing about the sweep")

        val next = start("next", "{wait: {ticks: 20}}")

        assertEquals(0, exitOf(next), next.output.readText())
        assertFalse(orphan.isAlive, "the orphaned server survived the next run")
        assertFalse(Files.exists(abandoned), "the orphaned run directory survived the next run")
    }

    private companion object {
        const val RUN_DIRECTORY = "blockwright-paper-"
        const val SERVER_LOGS = "blockwright-server-logs-"
    }
}
