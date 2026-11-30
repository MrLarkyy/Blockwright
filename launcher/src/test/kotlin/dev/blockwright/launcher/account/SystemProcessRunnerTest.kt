package dev.blockwright.launcher.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.readText

class SystemProcessRunnerTest {
    @TempDir lateinit var dir: Path

    private val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()

    private fun child(main: Class<*>, vararg args: String) =
        listOf(java, "-cp", System.getProperty("java.class.path"), main.name) + args

    @Test
    fun aToolThatHoldsItsOutputOpenIsStoppedAtTheDeadlineAndKilled() {
        val pidFile = dir.resolve("pid")
        val runner = SystemProcessRunner(Duration.ofSeconds(3))
        val started = System.nanoTime()

        assertThrows<IOException> { runner.run(child(Sleeper::class.java, pidFile.toString()), null) }

        assertTrue(Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(15))
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        val pid = pidFile.readText().trim().toLong()
        while (ProcessHandle.of(pid).map { it.isAlive }.orElse(false) && System.nanoTime() < deadline) Thread.sleep(50)
        assertFalse(ProcessHandle.of(pid).map { it.isAlive }.orElse(false))
    }

    @Test
    fun aToolThatFinishesReturnsItsExitCodeAndOutput() {
        val result = SystemProcessRunner().run(child(Printer::class.java, "known line"), null)
        assertEquals(0, result.exitCode)
        assertEquals("known line", result.stdout.trim())
    }

    @Test
    fun theOutputIsCappedAtSixteenKibibytes() {
        val result = SystemProcessRunner().run(child(Printer::class.java, "x".repeat(20_000)), null)
        assertEquals(16_384, result.stdout.length)
    }

    object Sleeper {
        @JvmStatic
        fun main(args: Array<String>) {
            Files.writeString(Path.of(args[0]), ProcessHandle.current().pid().toString())
            println("prompt")
            Thread.sleep(60_000)
        }
    }

    object Printer {
        @JvmStatic
        fun main(args: Array<String>) {
            print(args[0])
            System.out.flush()
        }
    }
}
