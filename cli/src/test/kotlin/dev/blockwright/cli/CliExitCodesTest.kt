package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.PrintStream

/** The exit codes docs/cli.md promises for what the command line itself decides. */
class CliExitCodesTest {
    private val stdout = ByteArrayOutputStream()
    private val stderr = ByteArrayOutputStream()

    private fun run(vararg args: String): Int =
        BlockwrightCli(emptyMap(), InputStream.nullInputStream(), stdout, PrintStream(stderr, true)) { error("accounts are not used here") }.run(args.toList())

    @Test
    fun noCommandAndAnUnknownCommandAreUsageErrorsOnStderr() {
        assertEquals(2, run())
        assertEquals(2, run("bogus"))

        assertTrue("usage:" in stderr.toString())
        assertEquals(0, stdout.size())
    }

    @Test
    fun helpPrintsTheUsageOnStdoutAndExitsZero() {
        listOf("help", "--help", "-h").forEach { assertEquals(0, run(it)) }

        assertTrue("blockwright serve" in stdout.toString())
        assertEquals(0, stderr.size())
    }

    @Test
    fun versionPrintsTheBuildAndTheRuntimeAndExitsZero() {
        assertEquals(0, run("--version"))
        assertEquals(0, run("version"))

        val first = stdout.toString().lines().first()
        assertTrue(first.startsWith("blockwright ${BuildInfo.version} (client ${BuildInfo.minecraftVersion}, Java "), first)
        assertTrue(System.getProperty("java.home") in first, first)
    }

    @Test
    fun badArgumentsOfEveryCommandAreUsageErrors() {
        assertEquals(2, run("serve", "--port", "x"))
        assertEquals(2, run("mcp", "--bogus"))
        assertEquals(2, run("account", "bogus"))
        assertEquals(2, run("run"))
    }
}
