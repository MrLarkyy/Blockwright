package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** The player must be within [within] blocks of the point. */
@Serializable
data class NearPoint(val x: Double, val y: Double, val z: Double, val within: Double)
