package dev.blockwright.orchestrator.scenario

import java.util.Locale

/**
 * The JUnit XML of a [ScenarioResult]: a testcase per step and per detector. Text comes from servers and clients, so
 * everything is escaped and characters XML 1.0 cannot carry are dropped.
 */
object JUnitXml {
    fun render(result: ScenarioResult): String {
        val cases = steps(result) + detectors(result) + run(result)
        val failures = cases.count { it.kind == Kind.FAILURE }
        val errors = cases.count { it.kind == Kind.ERROR }
        val skipped = cases.count { it.kind == Kind.SKIPPED }
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<testsuite name=\"${attribute(result.scenario)}\" tests=\"${cases.size}\" failures=\"$failures\" errors=\"$errors\" skipped=\"$skipped\" ")
            append("time=\"${seconds(result.durationMs)}\" timestamp=\"${attribute(result.startedAt)}\">\n")
            cases.forEach { case ->
                append("  <testcase classname=\"${attribute(result.scenario)}\" name=\"${attribute(case.name)}\" time=\"${seconds(case.millis)}\"")
                append(
                    when (case.kind) {
                        Kind.PASSED -> "/>\n"
                        Kind.SKIPPED -> ">\n    <skipped/>\n  </testcase>\n"
                        else -> ">\n    <${case.kind.tag} message=\"${attribute(case.message.lineSequence().first())}\">${text(case.message)}</${case.kind.tag}>\n  </testcase>\n"
                    },
                )
            }
            append("</testsuite>\n")
        }
    }

    /** [value] as the content of an element: markup escaped, characters outside XML 1.0 removed. */
    fun text(value: String): String = escape(value, attribute = false)

    /** [value] as the content of a double-quoted attribute; line breaks and tabs survive normalisation as references. */
    fun attribute(value: String): String = escape(value, attribute = true)

    private enum class Kind(val tag: String) { PASSED(""), FAILURE("failure"), ERROR("error"), SKIPPED("skipped") }

    private class Case(val name: String, val kind: Kind, val millis: Long, val message: String = "")

    private fun steps(result: ScenarioResult) = result.steps.map { step ->
        val kind = when (step.status) {
            ResultStatus.PASSED -> Kind.PASSED
            ResultStatus.FAILED -> Kind.FAILURE
            ResultStatus.ERROR -> Kind.ERROR
            ResultStatus.SKIPPED -> Kind.SKIPPED
        }
        Case(named("${step.index} ${step.kind}", step.client), kind, step.durationMs, step.message ?: step.status.name.lowercase())
    }

    private fun detectors(result: ScenarioResult) =
        result.clients?.flatMap { client -> client.detectors.map { detector(result, it, client.name) } }
            ?: result.detectors.map { detector(result, it, null) }

    private fun detector(result: ScenarioResult, name: String, client: String?): Case {
        val case = named("detector $name", client)
        val found = result.findings.filter { it.detector == name && it.client == client }
        return if (found.isEmpty()) Case(case, Kind.PASSED, 0)
        else Case(case, Kind.FAILURE, 0, found.joinToString("\n") { describe(it) })
    }

    private fun named(name: String, client: String?) = client?.let { "$name ($it)" } ?: name

    private fun run(result: ScenarioResult): List<Case> =
        if (result.status == ResultStatus.ERROR && result.steps.none { it.status == ResultStatus.ERROR }) listOf(Case("run", Kind.ERROR, 0, result.error ?: "error")) else emptyList()

    private fun describe(finding: Finding): String {
        val where = finding.step?.let { "step $it" } ?: "before the first step"
        val change = finding.previousDimension?.let { "$it -> ${finding.dimension}" } ?: finding.dimension.orEmpty()
        return "${finding.cause} loading screen during $where (event ${finding.seq}) $change".trim()
    }

    private fun seconds(millis: Long) = String.format(Locale.ROOT, "%.3f", millis / 1000.0)

    private fun escape(value: String, attribute: Boolean): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val code = value.codePointAt(index)
            index += Character.charCount(code)
            when {
                code == '&'.code -> out.append("&amp;")
                code == '<'.code -> out.append("&lt;")
                code == '>'.code -> out.append("&gt;")
                attribute && code == '"'.code -> out.append("&quot;")
                attribute && code == '\n'.code -> out.append("&#10;")
                attribute && code == '\r'.code -> out.append("&#13;")
                attribute && code == '\t'.code -> out.append("&#9;")
                allowed(code) -> out.appendCodePoint(code)
            }
        }
        return out.toString()
    }

    private fun allowed(code: Int) =
        code == 0x9 || code == 0xA || code == 0xD || code in 0x20..0xD7FF || code in 0xE000..0xFFFD || code in 0x10000..0x10FFFF
}
