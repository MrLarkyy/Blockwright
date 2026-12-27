package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class VelocityConfigTest {
    @TempDir
    lateinit var runDir: Path

    @Test
    fun aProxyIsConfiguredForLoopbackModernForwardingWithBackendsInListOrder() {
        VelocityConfig.write(runDir, 25600, ForwardingSecret("abc123"), listOf("lobby" to 25601, "arena" to 25602))

        val expected = listOf(
            "config-version = \"2.9\"",
            "bind = \"127.0.0.1:25600\"",
            "online-mode = false",
            "force-key-authentication = false",
            "player-info-forwarding-mode = \"modern\"",
            "forwarding-secret-file = \"forwarding.secret\"",
            "",
            "[servers]",
            "lobby = \"127.0.0.1:25601\"",
            "arena = \"127.0.0.1:25602\"",
            "try = [\"lobby\", \"arena\"]",
            "",
            "[forced-hosts]",
            "",
            "[advanced]",
            "login-ratelimit = 0",
            "",
            "[packet-limiter]",
            "interval = 7",
            "packets-per-second = -1",
            "bytes-per-second = -1",
            "decompressed-bytes-per-second = 5242880",
        ).joinToString("") { "$it\n" }
        assertEquals(expected, Files.readString(runDir.resolve("velocity.toml")))
        assertEquals("abc123", Files.readString(runDir.resolve("forwarding.secret")))
    }

    @Test
    fun aProxyIsConfiguredToSendNoMetrics() {
        VelocityConfig.write(runDir, 25600, ForwardingSecret("abc123"), listOf("lobby" to 25601))

        val lines = Files.readAllLines(runDir.resolve("plugins").resolve("bStats").resolve("config.txt"))
        assertEquals("enabled=false", lines.first())
        // Velocity replaces a file that has no server-uuid with an enabled one.
        assertEquals(1, lines.count { it.startsWith("server-uuid=") })
    }
}
