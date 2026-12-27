package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A point every client of the scenario reaches before any of them goes on. Needs named clients. */
@Serializable
@SerialName("sync")
data object SyncStep : ScenarioStep {
    override val kind get() = "sync"
}
