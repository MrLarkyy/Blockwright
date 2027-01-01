package dev.blockwright.orchestrator.scenario

import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.readText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.w3c.dom.Element

class BatchReportsTest {
    @TempDir lateinit var dir: Path

    private fun entry(run: Int, status: ResultStatus = ResultStatus.PASSED, message: String? = null, evidence: Path? = null) =
        RunEntry("t", run, status, 1000, message, evidence)

    private fun write(vararg tests: TestResult): List<Path> =
        BatchReports.write(BatchResult(tests.toList()), BatchOptions(4096, repeat = 2), dir)

    private fun suites(junit: Path): List<Element> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(junit.toFile())
        return elements(document.documentElement, "testsuite")
    }

    private fun elements(parent: Element, tag: String): List<Element> {
        val found = parent.getElementsByTagName(tag)
        return List(found.length) { found.item(it) as Element }
    }

    @Test
    fun `every row is its own suite and a row that did not always pass fails its verdict`() {
        val (_, junit) = write(
            TestResult("t[1: mode=a]", emptyMap(), listOf(entry(1), entry(2))),
            TestResult("t[2: mode=b]", emptyMap(), listOf(entry(2), entry(1, ResultStatus.FAILED, "denied"), entry(3))),
        )

        val (stable, unstable) = suites(junit)
        assertEquals(listOf("t[1: mode=a]", "t[2: mode=b]"), listOf(stable, unstable).map { it.getAttribute("name") })
        assertEquals("0", stable.getAttribute("failures"))
        assertEquals(listOf("run 1", "run 2", "run 3", "verdict"), elements(unstable, "testcase").map { it.getAttribute("name") })
        assertEquals(
            listOf("denied", "unstable: 1 of 3 runs did not pass (33 %)"),
            elements(unstable, "failure").map { it.getAttribute("message") },
        )
    }

    @Test
    fun `text from a server stays text in the junit report`() {
        val hostile = "</failure><testcase name=\"x\"/>&"

        val (_, junit) = write(TestResult(hostile, emptyMap(), listOf(entry(1, ResultStatus.ERROR, hostile))))

        val suite = suites(junit).single()
        assertEquals(hostile, suite.getAttribute("name"))
        assertEquals(hostile, elements(suite, "error").single().textContent)
        assertEquals(1, elements(suite, "testcase").size)
    }

    @Test
    fun `the summary gives the verdict, the rate and where the evidence of a run is`() {
        val evidence = dir.resolve("runs").resolve("t01-t-r002")

        val (summary, _) = write(
            TestResult("t", mapOf("mode" to JsonPrimitive("a")), listOf(entry(2, ResultStatus.FAILED, "denied", evidence), entry(1))),
        )

        val test = Json.parseToJsonElement(summary.readText()).jsonObject.getValue("tests").jsonArray.single().jsonObject
        assertEquals("unstable", test.getValue("verdict").jsonPrimitive.content)
        assertEquals("0.5", test.getValue("failureRate").jsonPrimitive.content)
        val runs = test.getValue("entries").jsonArray.map { it.jsonObject }
        assertEquals(listOf("1", "2"), runs.map { it.getValue("run").jsonPrimitive.content })
        assertEquals("runs/t01-t-r002", runs[1].getValue("evidence").jsonPrimitive.content)
    }
}
