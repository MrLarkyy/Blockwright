package dev.blockwright.serverrunner

import java.util.Locale
import kotlin.math.abs

/** Teleports [player] to the coordinates; values are checked, so nothing but numbers reaches the console. */
data class TeleportTarget(val player: String, val x: Double, val y: Double, val z: Double) {
    init {
        PlayerName.require(player)
        listOf(x, y, z).forEach { require(it.isFinite() && abs(it) <= LIMIT) { "a teleport coordinate is a number within +-$LIMIT" } }
    }

    internal fun command(): String = String.format(Locale.ROOT, "tp %s %.3f %.3f %.3f", player, x, y, z)

    private companion object {
        const val LIMIT = 30_000_000.0
    }
}
