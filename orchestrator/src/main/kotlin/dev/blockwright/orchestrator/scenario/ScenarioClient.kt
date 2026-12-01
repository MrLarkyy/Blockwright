package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** The `createSession` options of the run; without them a bot of the pool `bot` joins in the logic profile. */
@Serializable
data class ScenarioClient(
    val identity: ScenarioIdentity = ScenarioIdentity(type = "offline", pool = "bot"),
    val profile: String = "logic",
    val resourcePackPolicy: String = "accept",
)
