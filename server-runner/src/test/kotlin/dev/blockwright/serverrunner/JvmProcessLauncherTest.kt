package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class JvmProcessLauncherTest {
    @TempDir
    lateinit var workDir: Path

    @Test
    fun forwardingSecretVariablesOfTheCallerDoNotReachALaunchedProcess() {
        // Set on the Gradle test task: without them this test proves nothing.
        assertTrue(System.getenv().keys.containsAll(SECRETS), "the parent must carry $SECRETS")

        val process = JvmProcessLauncher().launch(FakeServers.command("print-env"), workDir)
        val inherited = process.inputStream.bufferedReader().readLines()

        assertEquals(0, process.waitFor())
        assertTrue(inherited.any { it.equals("PATH", ignoreCase = true) }, "$inherited")
        assertEquals(emptyList<String>(), inherited.filter { it in SECRETS })
    }

    private companion object {
        val SECRETS = listOf("VELOCITY_FORWARDING_SECRET", "PAPER_VELOCITY_SECRET")
    }
}
