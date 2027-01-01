package dev.blockwright.orchestrator.scenario

/** What all runs of one test came to. A run that ended in error did not pass. */
enum class TestVerdict {
    STABLE,
    UNSTABLE,
    FAILING,
    ;

    companion object {
        fun of(passed: Int, runs: Int): TestVerdict {
            require(runs > 0 && passed in 0..runs) { "a verdict needs at least one run" }
            return when (passed) {
                runs -> STABLE
                0 -> FAILING
                else -> UNSTABLE
            }
        }
    }
}
