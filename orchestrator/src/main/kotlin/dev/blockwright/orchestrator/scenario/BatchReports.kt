package dev.blockwright.orchestrator.scenario

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

/** Writes the two reports of a batch: `summary.json` and `junit.xml`. */
object BatchReports {
    const val SUMMARY_FILE = "summary.json"

    /** Creates [directory], the report directory of the batch, if needed and writes both files; returns their paths. */
    fun write(result: BatchResult, options: BatchOptions, directory: Path): List<Path> {
        Files.createDirectories(directory)
        val summaryFile = directory.resolve(SUMMARY_FILE)
        val junitFile = directory.resolve(ScenarioReports.JUNIT_FILE)
        Files.writeString(summaryFile, json(result, options, directory), Charsets.UTF_8)
        Files.writeString(junitFile, BatchJUnitXml.render(result), Charsets.UTF_8)
        return listOf(summaryFile, junitFile)
    }

    private fun json(result: BatchResult, options: BatchOptions, directory: Path): String {
        val summary = Summary(
            result.outcome.name.lowercase(),
            Options(options.repeat, options.untilFailure, options.parallel, options.maxClients, options.maxMemoryMiB, options.keepPassed),
            result.tests.map { test(it, directory) },
        )
        return ScenarioReports.format.encodeToString(Summary.serializer(), summary) + "\n"
    }

    private fun test(test: TestResult, directory: Path) = Test(
        test.title,
        test.values,
        test.verdict.name.lowercase(),
        test.entries.size,
        test.passed,
        test.failed,
        test.errors,
        test.failureRate,
        test.entries.sortedBy { it.run }.map { entry ->
            Run(
                entry.run,
                entry.status,
                entry.durationMs,
                entry.message,
                entry.evidence?.let { directory.relativize(it).joinToString("/") },
            )
        },
    )

    @Serializable
    private data class Summary(val outcome: String, val options: Options, val tests: List<Test>)

    @Serializable
    private data class Options(
        val repeat: Int,
        val untilFailure: Boolean,
        val parallel: Int,
        val maxClients: Int,
        val maxMemoryMiB: Long,
        val keepPassed: Boolean,
    )

    @Serializable
    private data class Test(
        val title: String,
        val values: Map<String, JsonPrimitive>,
        val verdict: String,
        val runs: Int,
        val passed: Int,
        val failed: Int,
        val errors: Int,
        val failureRate: Double,
        val entries: List<Run>,
    )

    @Serializable
    private data class Run(
        val run: Int,
        val status: ResultStatus,
        val durationMs: Long,
        val message: String?,
        val evidence: String?,
    )
}
