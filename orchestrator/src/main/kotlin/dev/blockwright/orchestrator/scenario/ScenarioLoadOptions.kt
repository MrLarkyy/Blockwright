package dev.blockwright.orchestrator.scenario

/** What the run adds to the file: a [server] that overrides the file's, and whether the run has a [managedServer] for `console` and `op` steps. */
data class ScenarioLoadOptions(val server: ScenarioTarget? = null, val managedServer: Boolean = false)
