package dev.blockwright.orchestrator.scenario

import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonPrimitive

/** All runs of one test (a file, or one row of its `parameters`), in run order. */
data class TestResult(
    val title: String,
    val values: Map<String, JsonPrimitive>,
    val entries: List<RunEntry>,
) {
    val passed: Int get() = entries.count { it.status == ResultStatus.PASSED }
    val failed: Int get() = entries.count { it.status == ResultStatus.FAILED }
    val errors: Int get() = entries.count { it.status == ResultStatus.ERROR }
    val verdict: TestVerdict get() = TestVerdict.of(passed, entries.size)

    /** The share of runs that did not pass, 0 to 1. */
    val failureRate: Double get() = (entries.size - passed).toDouble() / entries.size

    /** [failureRate] in percent for people: never "0 %" or "100 %" for a test that both passed and did not. */
    val failurePercent: Int
        get() = (failureRate * 100).roundToInt().let { if (verdict == TestVerdict.UNSTABLE) it.coerceIn(1, 99) else it }
}
