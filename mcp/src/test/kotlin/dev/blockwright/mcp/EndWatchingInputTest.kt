package dev.blockwright.mcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class EndWatchingInputTest {
    @Test
    fun theEndIsSignalledOnceTheLastByteHasBeenRead() {
        var ends = 0
        val input = EndWatchingInput(ByteArrayInputStream("ab".toByteArray())) { ends++ }

        assertEquals('a'.code, input.read())
        assertEquals(0, ends)
        assertEquals(1, input.read(ByteArray(8), 0, 8))
        assertEquals(0, ends)
        assertEquals(-1, input.read(ByteArray(8), 0, 8))
        assertEquals(1, ends)
    }

    @Test
    fun aFailedReadIsSignalledAndStillThrown() {
        var ends = 0
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("pipe broken")
        }
        val input = EndWatchingInput(broken) { ends++ }

        assertThrows(IOException::class.java) { input.read() }
        assertEquals(1, ends)
    }
}
