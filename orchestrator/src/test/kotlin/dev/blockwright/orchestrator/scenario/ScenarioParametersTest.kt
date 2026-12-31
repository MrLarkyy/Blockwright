package dev.blockwright.orchestrator.scenario

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ScenarioParametersTest {
    private fun file(parameters: String, message: String = "\${param.text}", port: String = "25565") = """
        |scenario: 0
        |name: t
        |server: {host: 127.0.0.1, port: $port}
        |parameters: $parameters
        |steps:
        |  - chat: {message: "$message"}
    """.trimMargin().toByteArray()

    private fun cases(bytes: ByteArray) = ScenarioLoader.loadCases(bytes)

    private fun problems(bytes: ByteArray) = assertThrows<ScenarioInvalidException> { cases(bytes) }.problems

    private fun messages(cases: List<ScenarioCase>) = cases.map { (it.scenario.steps.single() as ChatStep).message }

    @Test
    fun `a value that is only the placeholder keeps its type`() {
        val case = cases(file("[{p: 4000, text: a}]", port = "\"\${param.p}\"")).single()

        assertEquals(4000, case.scenario.server?.port)
    }

    @Test
    fun `each row fills the text around its placeholders`() {
        val cases = cases(file("[{who: bob, n: 1}, {who: eve, n: 2}]", "hi \${param.who} \${param.n}"))

        assertEquals(listOf("hi bob 1", "hi eve 2"), messages(cases))
        assertEquals(listOf("t[1: who=bob, n=1]", "t[2: who=eve, n=2]"), cases.map { it.title })
    }

    @Test
    fun `a long value is cut in the title only`() {
        val long = "x".repeat(41)

        val case = cases(file("[{text: $long}]")).single()

        assertEquals("t[1: text=${"x".repeat(40)}]", case.title)
        assertEquals(listOf(long), messages(listOf(case)))
    }

    @Test
    fun `a placeholder inside a value is not expanded again`() {
        val problem = problems(file("[{text: '\${param.other}', other: secret}]")).single()

        assertEquals("/steps/0/chat/message", problem.path)
        assertTrue(problem.message.startsWith("row 1: \${param.other} is not replaced"), problem.message)
    }

    @Test
    fun `an unknown key is a problem at the value that names it`() {
        val problem = problems(file("[{text: a}]", "\${param.nope}")).single()

        assertEquals(ScenarioProblem("/steps/0/chat/message", "row 1: unknown parameter nope, expected one of text"), problem)
    }

    @Test
    fun `a placeholder in a file without parameters is a problem at its value`() {
        val yaml = "scenario: 0\nname: t\nserver: {host: \"\${param.host}\", port: 1}\nsteps:\n  - wait: {ticks: 1}\n"

        val thrown = assertThrows<ScenarioInvalidException> { ScenarioLoader.load(yaml.toByteArray()) }

        assertEquals(listOf(ScenarioProblem("/server/host", "\${param.host} needs `parameters` in the file")), thrown.problems)
    }

    @Test
    fun `rows with different keys are refused naming the row`() {
        val problem = problems(file("[{text: a}, {other: b}]")).single()

        assertEquals("/parameters/1", problem.path)
        assertTrue(problem.message.startsWith("row 2: "), problem.message)
    }

    @Test
    fun `a bad value in the second row is reported with that row`() {
        val problems = problems(file("[{p: 1, text: a}, {p: 70000, text: a}]", port = "\"\${param.p}\""))

        assertEquals(listOf("/server/port"), problems.map { it.path })
        assertTrue(problems.single().message.startsWith("row 2: "), problems.single().message)
    }

    @Test
    fun `load refuses a file with parameters`() {
        val thrown = assertThrows<ScenarioInvalidException> { ScenarioLoader.load(file("[{text: a}]")) }

        assertEquals(listOf("/parameters"), thrown.problems.map { it.path })
    }

    @Test
    fun `aliases that multiply filled-in text past the file limit are refused`() {
        val long = "\${param.text}".repeat(100)
        val steps = "  - chat: &c {message: \"$long\"}\n" + "  - chat: *c\n".repeat(19)
        val yaml = "scenario: 0\nname: t\nserver: {host: h, port: 1}\nparameters: [{text: ${"y".repeat(256)}}]\nsteps:\n$steps"

        val problem = problems(yaml.toByteArray()).single()

        assertTrue("256 KiB" in problem.message, problem.message)
    }
}
