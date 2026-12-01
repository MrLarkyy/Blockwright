package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Walks to a point (`moveTo`); [tolerance] is horizontal, in blocks. */
@Serializable
@SerialName("move_to")
data class MoveToStep(
    val x: Double,
    val y: Double,
    val z: Double,
    val tolerance: Double = DEFAULT_TOLERANCE,
    val timeoutTicks: Int = DEFAULT_TIMEOUT_TICKS,
) : ScenarioStep {
    override val kind get() = "move_to"

    companion object {
        const val DEFAULT_TOLERANCE = 0.5
        const val DEFAULT_TIMEOUT_TICKS = 200
    }
}
