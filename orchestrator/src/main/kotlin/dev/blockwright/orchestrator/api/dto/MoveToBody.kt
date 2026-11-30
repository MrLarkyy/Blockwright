package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionAction
import kotlinx.serialization.Serializable

@Serializable
data class MoveToBody(val x: Double, val y: Double, val z: Double, val tolerance: Double? = null, val timeoutTicks: Int? = null) {
    fun toAction() = SessionAction.MoveTo(x, y, z, tolerance, timeoutTicks)
}
