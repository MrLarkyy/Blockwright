package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** Which detectors judge the run; each is on unless the file turns it off. */
@Serializable
data class ScenarioDetectors(val loadingScreen: Boolean = true)
