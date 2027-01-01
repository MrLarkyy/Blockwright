package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.SessionHarness
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.SystemMessage
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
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
        blocks.forEach { ScenarioLoader.loadCases(it.toByteArray(), ScenarioLoadOptions()) }
    }

    @Test
    fun `the lead example of scenarios_md passes against a client that answers like a server`() {
        val harness = SessionHarness()
        try {
            val scenario = ScenarioLoader.load(yamlBlocks(docs("scenarios.md")).first().toByteArray(), ScenarioLoadOptions())
            val result = runBlocking {
                val running = async(Dispatchers.Default) { ScenarioRunner(harness.service, harness.bus).run(scenario) }
                ScriptedAgent.join(harness.spawner, "bot1") { request, agent ->
                    if (request is Command) {
                        agent.send(SystemMessage("There are 0 of a max of 20 players online"))
                        CommandResult(request.id, CommandStatus.OK)
                    } else {
                        Done(request.id)
                    }
                }
                running.await()
            }

            assertEquals(ResultStatus.PASSED, result.status, result.toString())
            assertEquals(3, result.steps.size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `scenario_steps_md documents every step kind`() {
        val text = docs("scenario-steps.md")
        val kinds = listOf("all-steps", "two-clients").flatMap { name ->
            ScenarioLoader.load(
                Files.readAllBytes(Path.of(javaClass.getResource("/scenario/valid/$name.yaml")!!.toURI())),
                ScenarioLoadOptions(server = ScenarioTarget("h", 1), managedServer = true),
            ).steps.map { it.kind }
        }.distinct()

        assertEquals(13, kinds.size)
        kinds.forEach { assertTrue("| `$it` |" in text, it) }
    }
}
