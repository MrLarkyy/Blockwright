package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionAction
import kotlinx.serialization.Serializable

@Serializable
data class LookAtBody(val x: Double, val y: Double, val z: Double) {
    fun toAction() = SessionAction.LookAt(x, y, z)
}
