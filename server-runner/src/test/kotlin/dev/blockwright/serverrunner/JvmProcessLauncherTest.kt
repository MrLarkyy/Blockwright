package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class JvmProcessLauncherTest {
    @Test
    fun inheritedForwardingSecretVariablesDoNotReachAStartedProcess() {
        val environment = mutableMapOf("VELOCITY_FORWARDING_SECRET" to "a", "PAPER_VELOCITY_SECRET" to "b", "PATH" to "c")

        JvmProcessLauncher.removeForwardingSecrets(environment)

        assertEquals(mapOf("PATH" to "c"), environment)
    }
}
