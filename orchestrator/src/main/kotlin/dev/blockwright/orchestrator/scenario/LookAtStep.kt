package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Turns the player's view to a point (`lookAt`). */
@Serializable
@SerialName("look_at")
data class LookAtStep(val x: Double, val y: Double, val z: Double) : ScenarioStep {
    override val kind get() = "look_at"
}
