package dev.blockwright.orchestrator.scenario

import java.util.Locale
import kotlin.math.roundToInt

/** The JUnit XML of a [BatchResult]: a suite per test with a testcase per run and, for repeated runs, a `verdict` one. */
object BatchJUnitXml {
    fun render(result: BatchResult): String = buildString {
        val suites = result.tests.map { it to cases(it) }
        val all = suites.flatMap { it.second }
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<testsuites ${counts(all)}>\n")
        suites.forEach { (test, cases) ->
            val title = JUnitXml.attribute(test.title)
            append("  <testsuite name=\"$title\" ${counts(cases)} time=\"${seconds(cases.sumOf { it.millis })}\">\n")
            cases.forEach { case ->
                append("    <testcase classname=\"$title\" name=\"${case.name}\" time=\"${seconds(case.millis)}\"")
                if (case.tag == null) {
                    append("/>\n")
                } else {
                    append(">\n      <${case.tag} message=\"${JUnitXml.attribute(case.message.lineSequence().first())}\">")
                    append("${JUnitXml.text(case.message)}</${case.tag}>\n    </testcase>\n")
                }
            }
            append("  </testsuite>\n")
        }
        append("</testsuites>\n")
    }

    private class Case(val name: String, val millis: Long, val tag: String? = null, val message: String = "")

    private fun cases(test: TestResult): List<Case> {
        val runs = test.entries.sortedBy { it.run }.map { entry ->
            val tag = when (entry.status) {
                ResultStatus.PASSED, ResultStatus.SKIPPED -> null
                ResultStatus.FAILED -> "failure"
                ResultStatus.ERROR -> "error"
            }
            Case("run ${entry.run}", entry.durationMs, tag, entry.message ?: entry.status.name.lowercase())
        }
        return if (runs.size > 1) runs + verdict(test) else runs
    }

    private fun verdict(test: TestResult): Case {
        if (test.verdict == TestVerdict.STABLE) return Case("verdict", 0)
        val runs = test.entries.size
        // Never "0 %" or "100 %" for a test that both passed and did not.
        val percent = (test.failureRate * 100).roundToInt().let { if (test.verdict == TestVerdict.UNSTABLE) it.coerceIn(1, 99) else it }
        val message = "${test.verdict.name.lowercase()}: ${runs - test.passed} of $runs runs did not pass ($percent %)"
        return Case("verdict", 0, "failure", message)
    }

    private fun counts(cases: List<Case>) =
        "tests=\"${cases.size}\" failures=\"${cases.count { it.tag == "failure" }}\" errors=\"${cases.count { it.tag == "error" }}\""

    private fun seconds(millis: Long) = String.format(Locale.ROOT, "%.3f", millis / 1000.0)
}
