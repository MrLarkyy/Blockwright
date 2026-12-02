package dev.blockwright.orchestrator.session

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path

class ScreenshotFilesTest {
    @TempDir lateinit var dir: Path

    private fun write(id: Long, bytes: ByteArray): Path = ScreenshotFiles.path(dir, id).also { Files.write(it, bytes) }

    @Test
    fun `the path is built from the request id alone`() {
        assertTrue(ScreenshotFiles.path(dir, 7).endsWith("7.png"))
        assertTrue(ScreenshotFiles.path(dir, 7).startsWith(dir))
    }

    @Test
    fun `reads the file of the id when its size is the announced one`() {
        write(3, byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), ScreenshotFiles.read(dir, 3, 3))
    }

    @Test
    fun `a size other than the announced one is refused`() {
        write(3, byteArrayOf(1, 2, 3))
        assertThrows(SessionException.AgentFailed::class.java) { ScreenshotFiles.read(dir, 3, 4) }
    }

    @Test
    fun `a missing file is refused`() {
        assertThrows(SessionException.AgentFailed::class.java) { ScreenshotFiles.read(dir, 9, 1) }
    }

    @Test
    fun `a directory in place of the file is refused`() {
        Files.createDirectory(ScreenshotFiles.path(dir, 5))
        assertThrows(SessionException.AgentFailed::class.java) { ScreenshotFiles.read(dir, 5, 0) }
    }

    @Test
    fun `a link is refused and its target is left alone`() {
        val target = dir.resolve("secret.txt")
        Files.write(target, byteArrayOf(9, 9))
        val link = ScreenshotFiles.path(dir, 4)
        val linked = runCatching { Files.createSymbolicLink(link, target) }.isSuccess
        assumeTrue(linked, "symbolic links are not allowed here")
        assertThrows(SessionException.AgentFailed::class.java) { ScreenshotFiles.read(dir, 4, 2) }
        ScreenshotFiles.delete(dir, 4)
        assertFalse(Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertTrue(Files.exists(target))
    }

    @Test
    fun `a file over the cap is refused without reading it`() {
        val file = ScreenshotFiles.path(dir, 6)
        RandomAccessFile(file.toFile(), "rw").use { it.setLength(ScreenshotFiles.MAX_BYTES + 1) }
        assertThrows(SessionException.AgentFailed::class.java) { ScreenshotFiles.read(dir, 6, ScreenshotFiles.MAX_BYTES + 1) }
    }

    @Test
    fun `delete removes the file and is harmless when there is none`() {
        val file = write(2, byteArrayOf(1))
        ScreenshotFiles.delete(dir, 2)
        assertFalse(Files.exists(file))
        ScreenshotFiles.delete(dir, 2)
    }
}
