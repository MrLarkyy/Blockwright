package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

class ServerPropertiesTest {
    private val rcon = RconEndpoint(25602, "pw-1234")

    private fun render(overrides: Map<String, String> = emptyMap()) = ServerProperties.render(25601, rcon, overrides)

    private fun load(text: String) = Properties().apply { load(StringReader(text)) }

    @Test
    fun rconIsOnLoopbackWithTheRunnerChosenPortAndPassword() {
        val properties = load(render())

        assertEquals("true", properties.getProperty("enable-rcon"))
        assertEquals("25602", properties.getProperty("rcon.port"))
        assertEquals("pw-1234", properties.getProperty("rcon.password"))
        assertEquals("false", properties.getProperty("broadcast-rcon-to-ops"))
        assertEquals("127.0.0.1", properties.getProperty("server-ip"))
    }

    @Test
    fun offlineLocalhostDefaultsArePresent() {
        val properties = load(render())

        assertEquals("false", properties.getProperty("online-mode"))
        assertEquals("127.0.0.1", properties.getProperty("server-ip"))
        assertEquals("25601", properties.getProperty("server-port"))
        assertEquals("false", properties.getProperty("enable-query"))
        assertEquals("false", properties.getProperty("enforce-secure-profile"))
        // Left to Paper, a fresh server refuses every client as not whitelisted.
        assertEquals("false", properties.getProperty("white-list"))
        assertEquals("127.0.0.1", properties.getProperty("management-server-host"))
    }

    @Test
    fun protectedKeysCannotBeOverridden() {
        ServerProperties.PROTECTED_KEYS.forEach { key ->
            assertThrows(IllegalArgumentException::class.java) { render(mapOf(key to "true")) }
        }
    }

    @Test
    fun extraOverridesAreKept() {
        val properties = load(render(mapOf("level-type" to "minecraft:flat", "motd" to "plugin test")))

        assertEquals("minecraft:flat", properties.getProperty("level-type"))
        assertEquals("plugin test", properties.getProperty("motd"))
    }

    @Test
    fun valuesCannotSmuggleAProtectedKey() {
        assertThrows(IllegalArgumentException::class.java) { render(mapOf("motd" to "x\nonline-mode=true")) }
        assertThrows(IllegalArgumentException::class.java) { render(mapOf("online-mode\nmotd" to "x")) }

        // A trailing backslash would join the next line in java.util.Properties if it were not escaped.
        val properties = load(render(mapOf("motd" to "x\\")))

        assertEquals("x\\", properties.getProperty("motd"))
        assertEquals("false", properties.getProperty("online-mode"))
    }

    @Test
    fun writesServerPropertiesIntoTheRunDir(@TempDir runDir: Path) {
        ServerProperties.write(runDir, 25601, rcon)

        assertEquals("false", load(Files.readString(runDir.resolve("server.properties"))).getProperty("online-mode"))
    }
}
