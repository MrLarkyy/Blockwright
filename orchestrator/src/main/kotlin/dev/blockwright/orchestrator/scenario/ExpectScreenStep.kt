package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Reads the open screen (`getCurrentScreen`): its class name must equal [screen], or no screen must be open when [none] is true. */
@Serializable
@SerialName("expect_screen")
data class ExpectScreenStep(val screen: String? = null, val none: Boolean? = null) : ScenarioStep {
    override val kind get() = "expect_screen"
}
