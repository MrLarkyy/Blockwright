package dev.blockwright.orchestrator.scenario

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class RunEvidenceTest {
    @TempDir lateinit var dir: Path

    private fun result(status: ResultStatus) = ScenarioResult("t", status, "2026-12-31T00:00:00Z", 5)

    @ParameterizedTest
    @CsvSource("PASSED,false,false", "PASSED,true,true", "FAILED,false,true", "ERROR,false,true")
    fun `a run's directory stays only if it did not pass or was asked for`(status: ResultStatus, keepPassed: Boolean, stays: Boolean) {
        val evidence = RunEvidence(dir, keepPassed)
        val run = evidence.prepare(1, "t", 1).createDirectories()
        run.resolve("images").createDirectories().resolve("a.png").writeText("x")

        evidence.keep(run, result(status))

        assertEquals(stays, run.exists())
        assertEquals(stays, run.resolve("result.json").exists())
    }

    @Test
    fun `a hostile test name stays one directory under runs and touches no neighbour`() {
        val neighbour = dir.resolve("neighbour").createDirectories().resolve("keep.txt").apply { writeText("x") }

        val run = RunEvidence(dir, false).prepare(1, "../../neighbour", 1)

        assertEquals(dir.resolve("runs"), run.parent)
        assertEquals(true, neighbour.exists())
    }

    @Test
    fun `a rerun starts from an empty directory and leaves other runs alone`() {
        val evidence = RunEvidence(dir, false)
        val first = evidence.prepare(1, "..", 1).createDirectories()
        first.resolve("stale.txt").writeText("x")
        val other = evidence.prepare(1, "..", 2).createDirectories()

        val again = evidence.prepare(1, "..", 1)
        evidence.keep(again, result(ResultStatus.FAILED))

        assertEquals(setOf("result.json", "junit.xml"), again.listDirectoryEntries().map { it.name }.toSet())
        assertEquals(true, other.exists())
    }

    @Test
    fun `clearing a run directory does not follow a link out of it`() {
        val outside = dir.resolve("outside").createDirectories().resolve("keep.txt").apply { writeText("x") }
        val evidence = RunEvidence(dir.resolve("reports"), false)
        val run = evidence.prepare(1, "t", 1).createDirectories()
        assumeTrue(link(run.resolve("link"), outside.parent), "this system allows no links")

        evidence.prepare(1, "t", 1)

        assertEquals(false, run.exists())
        assertEquals(true, outside.exists())
    }

    private fun link(link: Path, target: Path): Boolean = try {
        Files.createSymbolicLink(link, target)
        true
    } catch (_: IOException) {
        // Windows refuses symbolic links without a privilege but lets anyone make a junction.
        System.getProperty("os.name").startsWith("Windows") &&
            ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
                .waitFor() == 0
    }
}
