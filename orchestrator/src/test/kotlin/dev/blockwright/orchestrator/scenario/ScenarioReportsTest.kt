package dev.blockwright.orchestrator.scenario

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.w3c.dom.Document
import org.w3c.dom.Element

class ScenarioReportsTest {
    private fun result(
        status: ResultStatus = ResultStatus.PASSED,
        steps: List<StepResult> = listOf(StepResult(0, "wait", ResultStatus.PASSED, 1500)),
        findings: List<Finding> = emptyList(),
        error: String? = null,
        name: String = "demo",
    ) = ScenarioResult(
        scenario = name, status = status, startedAt = "2026-12-01T10:00:00Z", durationMs = 2500, session = "s1", player = "bot_1",
        detectors = listOf("loading_screen"), steps = steps, findings = findings, error = error,
    )

    private fun parse(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }

    private fun cases(document: Document) = document.getElementsByTagName("testcase").let { list -> (0 until list.length).map { list.item(it) as Element } }

    @Test
    fun `the json carries lowercase statuses and leaves out absent values`() {
        val json = ScenarioReports.json(result())

        assertTrue(json.contains("\"status\": \"passed\""), json)
        assertFalse(json.contains("\"error\""), json)
        assertFalse(json.contains("null"), json)
        assertTrue(json.endsWith("\n"))
    }

    @Test
    fun `a finding is reported with its step and an absent previous dimension is omitted`() {
        val json = ScenarioReports.json(result(ResultStatus.FAILED, findings = listOf(Finding("loading_screen", "reconnect", "minecraft:overworld", null, 9, 0))))

        assertTrue(json.contains("\"cause\": \"reconnect\""), json)
        assertTrue(json.contains("\"step\": 0"), json)
        assertFalse(json.contains("previousDimension"), json)
    }

    @Test
    fun `the junit xml parses and its counts match`() {
        val xml = JUnitXml.render(
            result(
                ResultStatus.FAILED,
                steps = listOf(
                    StepResult(0, "chat", ResultStatus.PASSED, 10),
                    StepResult(1, "command", ResultStatus.FAILED, 20, "expected ok, got no_permission"),
                    StepResult(2, "wait", ResultStatus.SKIPPED, 0),
                ),
            ),
        )
        val document = parse(xml)
        val suite = document.documentElement

        assertEquals("testsuite", suite.tagName)
        assertEquals("4", suite.getAttribute("tests"))
        assertEquals("1", suite.getAttribute("failures"))
        assertEquals("0", suite.getAttribute("errors"))
        assertEquals("1", suite.getAttribute("skipped"))
        assertEquals(listOf("0 chat", "1 command", "2 wait", "detector loading_screen"), cases(document).map { it.getAttribute("name") })
    }

    @Test
    fun `a detector with findings is a failed testcase with a line per finding`() {
        val findings = listOf(
            Finding("loading_screen", "reconnect", "minecraft:overworld", null, 9, 0),
            Finding("loading_screen", "respawn", "minecraft:the_nether", "minecraft:overworld", 12, 1),
        )
        val document = parse(JUnitXml.render(result(ResultStatus.FAILED, findings = findings)))
        val failure = cases(document).last().getElementsByTagName("failure").item(0)

        assertEquals(2, failure.textContent.lines().size, failure.textContent)
        assertTrue(failure.textContent.contains("reconnect loading screen during step 0"), failure.textContent)
        assertTrue(failure.textContent.contains("minecraft:the_nether -> minecraft:overworld") || failure.textContent.contains("minecraft:overworld -> minecraft:the_nether"), failure.textContent)
    }

    @Test
    fun `a finding from before the first step is described without a step`() {
        val findings = listOf(Finding("loading_screen", "respawn", seq = 3))
        val document = parse(JUnitXml.render(result(ResultStatus.FAILED, findings = findings)))

        assertEquals("respawn loading screen before the first step (event 3)", cases(document).last().textContent.trim())
    }

    @Test
    fun `junit names carry the client of a step and of a detector`() {
        val watched = listOf("loading_screen")
        val twoClients = result(
            ResultStatus.FAILED,
            steps = listOf(StepResult(0, "sync", ResultStatus.PASSED, 0), StepResult(1, "command", ResultStatus.PASSED, 5, client = "alice")),
            findings = listOf(Finding("loading_screen", "reconnect", seq = 9, step = 1, client = "bob")),
        ).copy(
            clients = listOf(
                ClientResult("alice", ResultStatus.PASSED, detectors = watched),
                ClientResult("bob", ResultStatus.FAILED, detectors = watched),
            ),
        )

        val cases = cases(parse(JUnitXml.render(twoClients)))

        assertEquals(
            listOf("0 sync", "1 command (alice)", "detector loading_screen (alice)", "detector loading_screen (bob)"),
            cases.map { it.getAttribute("name") },
        )
        assertEquals(listOf(0, 0, 0, 1), cases.map { it.getElementsByTagName("failure").length })
    }

    @Test
    fun `an error with no failing step still yields an error testcase`() {
        val document = parse(JUnitXml.render(result(ResultStatus.ERROR, steps = emptyList(), error = "the session ended: client_crashed")))

        assertEquals("1", document.documentElement.getAttribute("errors"))
        assertTrue(cases(document).any { it.getAttribute("name") == "run" })
    }

    @Test
    fun `markup in text from the server cannot break out of the document`() {
        val hostile = "\"><injected/> & <![CDATA[ x ]]> \n second line"
        val xml = JUnitXml.render(result(ResultStatus.FAILED, steps = listOf(StepResult(0, "command", ResultStatus.FAILED, 1, hostile)), name = hostile))
        val document = parse(xml)

        assertEquals(0, document.getElementsByTagName("injected").length)
        assertEquals(hostile, document.documentElement.getAttribute("name"))
        assertEquals(hostile, document.getElementsByTagName("failure").item(0).textContent)
    }

    @Test
    fun `characters xml 1_0 cannot carry are dropped and an emoji survives`() {
        val message = "a\u0001b\u0008c￾d\uD800e😀f"
        val document = parse(JUnitXml.render(result(ResultStatus.FAILED, steps = listOf(StepResult(0, "command", ResultStatus.FAILED, 1, message)))))

        assertEquals("abcde😀f", document.getElementsByTagName("failure").item(0).textContent)
    }

    @Test
    fun `times use a dot whatever the default locale`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val xml = JUnitXml.render(result())
            assertTrue(xml.contains("time=\"2.500\""), xml)
            assertTrue(xml.contains("time=\"1.500\""), xml)
            parse(xml)
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `write creates the directory and both files`(@TempDir temp: Path) {
        val written = ScenarioReports.write(result(), temp.resolve("out").resolve("nested"))

        assertEquals(listOf("result.json", "junit.xml"), written.map { it.fileName.toString() })
        assertTrue(written.all { Files.size(it) > 0 })
        parse(Files.readString(written[1]))
    }
}
