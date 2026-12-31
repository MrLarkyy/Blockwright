package dev.blockwright.orchestrator.scenario

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/** Writes the two reports of a run: `result.json` and `junit.xml`. */
@OptIn(ExperimentalSerializationApi::class)
object ScenarioReports {
    const val JSON_FILE = "result.json"
    const val JUNIT_FILE = "junit.xml"

    internal val format = Json {
        prettyPrint = true
        explicitNulls = false
        encodeDefaults = true
    }

    fun json(result: ScenarioResult): String = format.encodeToString(ScenarioResult.serializer(), result) + "\n"

    /** Creates [directory] if needed and writes both files into it; returns their paths. */
    fun write(result: ScenarioResult, directory: Path): List<Path> {
        Files.createDirectories(directory)
        val jsonFile = directory.resolve(JSON_FILE)
        val junitFile = directory.resolve(JUNIT_FILE)
        Files.writeString(jsonFile, json(result), Charsets.UTF_8)
        Files.writeString(junitFile, JUnitXml.render(result), Charsets.UTF_8)
        return listOf(jsonFile, junitFile)
    }
}
