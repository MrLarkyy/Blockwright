package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Walk in a straight line to the position; answered by [Done] on arrival or a `move_failed` error. */
@Serializable
@SerialName("move_to")
data class MoveTo(
    override val id: Long,
    val x: Double,
    val y: Double,
    val z: Double,
    val tolerance: Double = DEFAULT_TOLERANCE,
    val timeoutTicks: Int = DEFAULT_TIMEOUT_TICKS,
) : AgentRequest {
    init {
        MessageRules.coordinate("x", x)
        MessageRules.coordinate("y", y)
        MessageRules.coordinate("z", z)
        require(tolerance.isFinite() && tolerance in MIN_TOLERANCE..MAX_TOLERANCE) { "tolerance must be $MIN_TOLERANCE-$MAX_TOLERANCE" }
        require(timeoutTicks in 1..MAX_TIMEOUT_TICKS) { "timeoutTicks must be 1-$MAX_TIMEOUT_TICKS" }
    }

    companion object {
        const val DEFAULT_TOLERANCE = 0.5
        const val DEFAULT_TIMEOUT_TICKS = 200
        private const val MIN_TOLERANCE = 0.1
        private const val MAX_TOLERANCE = 16.0
        private const val MAX_TIMEOUT_TICKS = 12_000
    }
}
