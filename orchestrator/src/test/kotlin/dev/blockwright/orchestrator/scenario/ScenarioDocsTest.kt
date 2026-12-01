package dev.blockwright.orchestrator.scenario

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScenarioDocsTest {
    private fun docs(name: String): String {
        var dir: Path? = Path.of("").toAbsolutePath()
        while (dir != null) {
            val file = dir.resolve("docs").resolve(name)
            if (Files.isRegularFile(file)) return Files.readString(file)
            dir = dir.parent
        }
        error("docs/$name not found")
    }

    private fun yamlBlocks(text: String) = Regex("```yaml\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.groupValues[1] }.toList()

    @Test
    fun `every yaml example in scenarios_md is a valid scenario`() {
        val blocks = yamlBlocks(docs("scenarios.md"))

        assertTrue(blocks.isNotEmpty())
        blocks.forEach { ScenarioLoader.load(it.toByteArray(), ScenarioLoadOptions()) }
    }

    @Test
    fun `scenario_steps_md documents every step kind`() {
        val text = docs("scenario-steps.md")
        val kinds = ScenarioLoader.load(
            Files.readAllBytes(Path.of(javaClass.getResource("/scenario/valid/all-steps.yaml")!!.toURI())),
            ScenarioLoadOptions(server = ScenarioTarget("h", 1), managedServer = true),
        ).steps.map { it.kind }.distinct()

        assertEquals(11, kinds.size)
        kinds.forEach { assertTrue("| `$it` |" in text, it) }
    }
}
