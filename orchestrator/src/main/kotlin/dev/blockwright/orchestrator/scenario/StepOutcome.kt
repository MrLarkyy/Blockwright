package dev.blockwright.orchestrator.scenario

/** How one step ended: it held, it did not hold, or it could not be carried out. */
sealed interface StepOutcome {
    data object Passed : StepOutcome

    data class Failed(val message: String) : StepOutcome

    data class Broken(val message: String) : StepOutcome
}
