package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Lets time pass: exactly one of [ticks] and [seconds] is set (the schema enforces it). */
@Serializable
@SerialName("wait")
data class WaitStep(val ticks: Int? = null, val seconds: Int? = null) : ScenarioStep {
    override val kind get() = "wait"
}
