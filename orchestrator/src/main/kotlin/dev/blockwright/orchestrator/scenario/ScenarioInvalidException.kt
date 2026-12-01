package dev.blockwright.orchestrator.scenario

/** The scenario file cannot be run; nothing was started. */
class ScenarioInvalidException(val problems: List<ScenarioProblem>) :
    IllegalArgumentException(problems.joinToString("; ", prefix = "invalid scenario: ")) {
    constructor(path: String, message: String) : this(listOf(ScenarioProblem(path, message)))
}
