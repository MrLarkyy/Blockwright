package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ForwardingSecretTest {
    @TempDir
    lateinit var temp: Path

    private val value = "0123456789abcdef0123456789abcdef"
    private val secret = ForwardingSecret(value)

    @Test
    fun renderingASecretDoesNotShowItsValue() {
        assertFalse("$secret".contains(value))
    }

    @Test
    fun aFailedBackendStartDoesNotPutTheSecretInTheError() {
        RunnerFixture(temp, mode = "exit-early").use { fixture ->
            val failure = assertThrows(ServerStartException::class.java) {
                fixture.runner.start(fixture.config(acceptEula = true), secret)
            }

            assertFalse(failure.stackTraceToString().contains(value))
        }
    }
}
