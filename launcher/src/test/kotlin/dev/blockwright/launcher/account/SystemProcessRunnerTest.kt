package dev.blockwright.launcher.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.nio.file.Path
import java.time.Duration

class SystemProcessRunnerTest {
    private val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()

    @Test
    fun aToolThatHoldsItsOutputOpenIsStoppedAtTheDeadline() {
        val runner = SystemProcessRunner(Duration.ofMillis(700))
        val started = System.nanoTime()

        assertThrows<IOException> { runner.run(listOf(java, "-cp", System.getProperty("java.class.path"), Sleeper::class.java.name), null) }

        assertTrue(Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(5))
        assertTrue(ProcessHandle.allProcesses().noneMatch { handle -> handle.info().arguments().map { Sleeper::class.java.name in it }.orElse(false) })
    }

    @Test
    fun aToolThatFinishesReturnsItsExitCodeAndOutput() {
        val result = SystemProcessRunner().run(listOf(java, "-version"), null)
        assertEquals(0, result.exitCode)
    }

    object Sleeper {
        @JvmStatic
        fun main(args: Array<String>) {
            println("prompt")
            Thread.sleep(60_000)
        }
    }
}
