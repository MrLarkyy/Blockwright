package dev.blockwright.serverrunner

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One RCON packet: little-endian length, request id, type, body and two terminating zero bytes. */
internal class RconFrame(val id: Int, val type: Int, val body: ByteArray) {
    fun writeTo(out: OutputStream) {
        val length = OVERHEAD + body.size
        val buffer = ByteBuffer.allocate(4 + length).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(length).putInt(id).putInt(type).put(body).put(0).put(0)
        out.write(buffer.array())
        out.flush()
    }

    companion object {
        const val AUTH = 3
        const val EXEC = 2
        const val MARKER = 100
        const val MAX_LENGTH = 16 * 1024
        private const val OVERHEAD = 10

        fun read(input: InputStream): RconFrame {
            val data = DataInputStream(input)
            val length = Integer.reverseBytes(data.readInt())
            if (length < OVERHEAD || length > MAX_LENGTH) throw ServerRunnerException("the RCON server sent a frame of $length bytes")
            val payload = ByteArray(length)
            try {
                data.readFully(payload)
            } catch (e: EOFException) {
                throw ServerRunnerException("the RCON connection closed inside a frame", e)
            }
            val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            val id = buffer.getInt()
            val type = buffer.getInt()
            return RconFrame(id, type, payload.copyOfRange(8, length - 2))
        }
    }
}
