package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** Who joins, in the shape of the API's `identity`: `offline` with a `name` or a `pool`, or `microsoft` with an `account`. */
@Serializable
data class ScenarioIdentity(val type: String, val name: String? = null, val pool: String? = null, val account: String? = null)
