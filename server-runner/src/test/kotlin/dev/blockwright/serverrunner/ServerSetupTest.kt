package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ServerSetupTest {
    @Test
    fun partsBecomeConsoleCommandsInAFixedOrder() {
        val setup = ServerSetup(
            time = "noon",
            weather = Weather.THUNDER,
            gameRules = mapOf("respawn_radius" to "0"),
            gameModes = mapOf("Alice_1" to GameMode.CREATIVE),
            teleports = listOf(TeleportTarget("Alice_1", 1.5, 64.0, -2.25)),
        )

        assertEquals(
            listOf("gamerule respawn_radius 0", "time set noon", "weather thunder", "gamemode creative Alice_1", "tp Alice_1 1.500 64.000 -2.250"),
            setup.commands(),
        )
        assertEquals(emptyList<String>(), ServerSetup().commands())
    }

    @Test
    fun valuesThatCouldCarryAnotherCommandAreRefused() {
        listOf("day; stop", "day\nstop", "1 2", "", "123456789").forEach { time ->
            assertThrows(IllegalArgumentException::class.java) { ServerSetup(time = time) }
        }
        assertThrows(IllegalArgumentException::class.java) { ServerSetup(gameRules = mapOf("a b" to "1")) }
        assertThrows(IllegalArgumentException::class.java) { ServerSetup(gameRules = mapOf("rule" to "1\nstop")) }
        assertThrows(IllegalArgumentException::class.java) { ServerSetup(gameRules = mapOf("Rule" to "1")) }
        assertThrows(IllegalArgumentException::class.java) { ServerSetup(gameModes = mapOf("a b" to GameMode.SURVIVAL)) }
        assertThrows(IllegalArgumentException::class.java) { TeleportTarget("ab", 0.0, 0.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { TeleportTarget("Alice", Double.NaN, 0.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { TeleportTarget("Alice", 0.0, 1e9, 0.0) }
    }

    @Test
    fun tickTimesAreAccepted() {
        assertEquals(listOf("time set 6000"), ServerSetup(time = "6000").commands())
    }
}
