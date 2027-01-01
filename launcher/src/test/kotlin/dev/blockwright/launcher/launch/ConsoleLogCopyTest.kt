package dev.blockwright.launcher.launch

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class ConsoleLogCopyTest {
    @TempDir lateinit var dir: Path

    private fun copy(text: String, maxBytes: Long, secrets: List<String> = emptyList()): List<String> {
        val source = Files.writeString(dir.resolve("console.log"), text)
        val target = dir.resolve("client.log")
        ConsoleLogCopy.copy(source, target, secrets, maxBytes)
        return Files.readAllLines(target)
    }

    @Test
    fun `a log over the limit keeps its last full lines`() {
        val kept = copy("first line\nsecond line\nthird\nfourth\n", maxBytes = 15)

        assertEquals(listOf("[the start of this log was cut: only its end is kept]", "third", "fourth"), kept)
    }

    @Test
    fun `a tail that starts exactly on a line keeps that line`() {
        val kept = copy("first line\nsecond line\nthird\nfourth\n", maxBytes = 13)

        assertEquals(listOf("[the start of this log was cut: only its end is kept]", "third", "fourth"), kept)
    }

    @Test
    fun `blank secrets leave a log within the limit as it was`() {
        val kept = copy("a b\nc\n", maxBytes = 6, secrets = listOf("", " "))

        assertEquals(listOf("a b", "c"), kept)
    }
}
