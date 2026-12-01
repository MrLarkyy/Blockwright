package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Reads the player's state (`getPlayerState`) and requires every given field to match; at least one is given. */
@Serializable
@SerialName("expect_player")
data class ExpectPlayerStep(val gameMode: String? = null, val dimension: String? = null, val near: NearPoint? = null) : ScenarioStep {
    override val kind get() = "expect_player"
    override val texts get() = listOfNotNull(dimension?.let { "dimension" to it })
}
