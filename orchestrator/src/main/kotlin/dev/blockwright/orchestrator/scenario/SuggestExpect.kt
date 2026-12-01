package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** The completion a `suggest` step must find. */
@Serializable
data class SuggestExpect(val contains: String)
