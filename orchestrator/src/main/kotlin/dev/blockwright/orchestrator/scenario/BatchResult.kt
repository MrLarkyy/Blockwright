package dev.blockwright.orchestrator.scenario

/** The tests of a finished batch, in the order they were given. */
data class BatchResult(val tests: List<TestResult>) {
    /** In rising severity: the batch takes the worst of its tests. */
    enum class Outcome { STABLE, UNSTABLE, FAILING, ERROR }

    /** A run that could not judge outweighs every verdict. */
    val outcome: Outcome
        get() = when {
            tests.any { it.errors > 0 } -> Outcome.ERROR
            tests.any { it.verdict == TestVerdict.FAILING } -> Outcome.FAILING
            tests.any { it.verdict == TestVerdict.UNSTABLE } -> Outcome.UNSTABLE
            else -> Outcome.STABLE
        }
}
