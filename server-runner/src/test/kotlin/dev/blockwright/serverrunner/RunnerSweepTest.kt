package dev.blockwright.serverrunner

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** What a server start leaves behind when it is cut short, and what the next sweep does with it. */
class RunnerSweepTest {
    @TempDir lateinit var temp: Path

    private val leftovers = mutableListOf<ProcessHandle>()

    @AfterEach
    fun endLeftovers() {
        leftovers.forEach { ProcessTree.kill(it) }
    }

    /** Starts a server in a [RunnerParent] JVM, then kills that JVM without hooks. */
    private fun orphan(mode: String, tmp: Path): Pair<ProcessHandle, Path> {
        val parent = ProcessBuilder(
            JavaRequirement.currentJava().toString(), "-Xmx128m", "-Djava.io.tmpdir=$tmp",
            "-cp", System.getProperty("java.class.path"), RunnerParent::class.java.name,
            Files.createDirectory(temp.resolve("work")).toString(), mode,
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            val line = parent.inputStream.bufferedReader().lineSequence().first { it.startsWith(RunnerParent.SERVER_LINE) }
            val (pid, runDir) = line.removePrefix(RunnerParent.SERVER_LINE).split(' ', limit = 2)
            val server = ProcessHandle.of(pid.toLong()).orElseThrow().also { leftovers += it }
            return server to Path.of(runDir)
        } finally {
            parent.destroyForcibly().waitFor()
        }
    }

    @Test
    fun aSweepEndsTheServerAndDirectoryOfAHardKilledOwner() {
        val tmp = Files.createDirectory(temp.resolve("tmp"))
        val (server, runDir) = orphan("discard", tmp)
        assertTrue(server.isAlive)

        assertEquals(listOf(runDir), RunDirectory.sweep(tmp))
        assertFalse(server.isAlive)
        assertFalse(Files.exists(runDir))
    }

    @Test
    fun aSweepKeepsTheDirectoryTheUserAskedToKeep() {
        val tmp = Files.createDirectory(temp.resolve("tmp"))
        val (_, runDir) = orphan("keep", tmp)

        assertEquals(emptyList<Path>(), RunDirectory.sweep(tmp))
        assertTrue(Files.exists(runDir))
    }

    @Test
    fun anInterruptWhileWaitingForReadinessLeavesNoProcessAndNoDirectory() {
        RunnerFixture(temp, "never-ready").use { fixture ->
            fixture.launcher.onLaunch = { Thread.currentThread().interrupt() }

            assertThrows(InterruptedException::class.java) { fixture.start(fixture.config(acceptEula = true)) }

            assertTrue(Thread.interrupted())
            assertEquals(listOf(false), fixture.launcher.processes.map { it.isAlive })
            assertFalse(Files.exists(fixture.runDirsCreated.single()))
        }
    }
}
