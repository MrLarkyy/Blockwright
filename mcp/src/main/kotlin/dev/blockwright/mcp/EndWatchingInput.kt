package dev.blockwright.mcp

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** Calls [onEnd] when a read hits the end of [source] or fails, so a caller never waits on a transport that missed it. */
internal class EndWatchingInput(source: InputStream, private val onEnd: () -> Unit) : FilterInputStream(source) {
    override fun read(): Int = watch { super.read() }

    override fun read(b: ByteArray, off: Int, len: Int): Int = watch { super.read(b, off, len) }

    private fun watch(read: () -> Int): Int {
        val result = try {
            read()
        } catch (e: IOException) {
            onEnd()
            throw e
        }
        if (result < 0) onEnd()
        return result
    }
}
