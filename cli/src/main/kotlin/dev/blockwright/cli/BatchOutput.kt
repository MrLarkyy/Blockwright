package dev.blockwright.cli

import dev.blockwright.orchestrator.scenario.BatchResult
import dev.blockwright.orchestrator.scenario.KeptLog
import dev.blockwright.orchestrator.scenario.RunEntry
import dev.blockwright.orchestrator.scenario.TestResult
import java.io.PrintStream
import java.nio.file.Path

/** What a batch prints: a line per finished run, then a line per test and the files written. */
internal class BatchOutput(private val out: PrintStream) {
    fun run(entry: RunEntry) {
        val message = entry.message?.let { ": ${printable(it)}" }.orEmpty()
        val evidence = entry.evidence?.let { " (kept in $it)" }.orEmpty()
        out.println("scenario ${entry.test} run ${entry.run}: ${entry.status.name.lowercase()}$message$evidence")
        entry.logs.forEach { out.println("  ${logLine(it)}") }
    }

    fun tests(result: BatchResult) = result.tests.forEach { out.println(line(it)) }

    fun written(paths: List<Path>) = paths.forEach { out.println("wrote $it") }

    private fun line(test: TestResult): String {
        val counts = buildString {
            append("${test.passed} of ${test.entries.size} passed")
            if (test.passed < test.entries.size) {
                if (test.failed > 0) append(", ${test.failed} failed")
                if (test.errors > 0) append(", ${test.errors} error")
                append(" (${test.failurePercent} %)")
            }
        }
        return "${test.verdict.name.lowercase()} ${test.title}: $counts"
    }

    companion object {
        /** A message can carry text of the server; it stays on its line and cannot drive the terminal. */
        fun printable(text: String) = text.lineSequence().first().filterNot(Char::isISOControl)

        fun logLine(log: KeptLog): String {
            val who = log.client?.let { " ($it)" }.orEmpty()
            return log.file?.let { "client log$who: ${it.toAbsolutePath()}" } ?: "client log$who could not be kept"
        }
    }
}
