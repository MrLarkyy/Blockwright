package dev.blockwright.agent.control

import java.io.Closeable
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A loopback WebSocket peer just big enough for one client: handshake, masked text in, plain text out. */
class RawWebSocketServer : Closeable {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val frames = LinkedBlockingQueue<String>()
    @Volatile private var out: OutputStream? = null
    @Volatile private var socket: Socket? = null

    val port: Int get() = server.localPort
    val headers = LinkedBlockingQueue<Map<String, String>>()
    private val closes = LinkedBlockingQueue<Int>()

    init {
        Thread({ serve() }, "raw-websocket-server").apply { isDaemon = true }.start()
    }

    fun received(): String? = frames.poll(WAIT_SECONDS, TimeUnit.SECONDS)

    /** The status code of the close frame the client sent. */
    fun closeCode(): Int? = closes.poll(WAIT_SECONDS, TimeUnit.SECONDS)

    fun sendText(text: String, fragments: Int = 1) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val size = (bytes.size + fragments - 1) / fragments
        val stream = checkNotNull(out) { "no client connected" }
        synchronized(stream) {
            for (i in 0 until fragments) {
                val part = bytes.copyOfRange(i * size, minOf(bytes.size, (i + 1) * size))
                val last = i == fragments - 1
                writeFrame(stream, (if (last) FIN else 0) or (if (i == 0) TEXT else CONTINUATION), part)
            }
        }
    }

    fun sendBinary() = writeFrame(checkNotNull(out), FIN or BINARY, byteArrayOf(1))

    fun sendClose() = writeFrame(checkNotNull(out), FIN or CLOSE, byteArrayOf(0x03, 0xE9.toByte()))

    override fun close() {
        socket?.close()
        server.close()
    }

    private fun serve() {
        val client = runCatching { server.accept() }.getOrNull() ?: return
        socket = client
        runCatching {
            val input = DataInputStream(client.getInputStream().buffered())
            val head = readHeaders(input)
            headers.add(head)
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest((head.getValue("sec-websocket-key") + GUID).toByteArray()),
            )
            client.getOutputStream().apply {
                write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
                flush()
            }
            out = client.getOutputStream()
            while (true) readFrame(input)?.let(frames::add) ?: break
        }
    }

    private fun readHeaders(input: DataInputStream): Map<String, String> {
        val lines = generateSequence { readLine(input) }.takeWhile { it.isNotEmpty() }.toList()
        return lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
    }

    private fun readLine(input: DataInputStream): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) return line.toString().trimEnd('\r')
            line.append(c.toChar())
        }
    }

    private fun readFrame(input: DataInputStream): String? {
        val first = input.read()
        if (first < 0) return null
        val opcode = first and OPCODE_MASK
        var length = (input.read() and LEN_MASK).toLong()
        if (length == 126L) length = input.readUnsignedShort().toLong() else if (length == 127L) length = input.readLong()
        val mask = ByteArray(MASK_BYTES).also(input::readFully)
        val payload = ByteArray(length.toInt()).also(input::readFully)
        for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % MASK_BYTES].toInt()).toByte()
        if (opcode == CLOSE) {
            closes.add(if (payload.size >= 2) ((payload[0].toInt() and 0xff) shl 8) or (payload[1].toInt() and 0xff) else NO_STATUS)
            return null
        }
        return if (opcode == TEXT) String(payload, Charsets.UTF_8) else ""
    }

    private fun writeFrame(stream: OutputStream, header: Int, payload: ByteArray) {
        stream.write(header)
        when {
            payload.size < 126 -> stream.write(payload.size)
            payload.size < 65536 -> stream.write(byteArrayOf(126.toByte(), (payload.size shr 8).toByte(), payload.size.toByte()))
            else -> stream.write(byteArrayOf(127, 0, 0, 0, 0, (payload.size shr 24).toByte(), (payload.size shr 16).toByte(), (payload.size shr 8).toByte(), payload.size.toByte()))
        }
        stream.write(payload)
        stream.flush()
    }

    private companion object {
        const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        const val FIN = 0x80
        const val CONTINUATION = 0
        const val TEXT = 1
        const val BINARY = 2
        const val CLOSE = 8
        const val OPCODE_MASK = 0x0f
        const val LEN_MASK = 0x7f
        const val MASK_BYTES = 4
        const val WAIT_SECONDS = 10L
        const val NO_STATUS = 1005
    }
}
