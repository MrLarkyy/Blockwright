package dev.blockwright.orchestrator.scenario

/** One reason a scenario file is invalid: a JSON pointer into the file's data (`/steps/2/console/command`) and the message. */
data class ScenarioProblem(val path: String, val message: String) {
    override fun toString() = "$path: $message"
}
