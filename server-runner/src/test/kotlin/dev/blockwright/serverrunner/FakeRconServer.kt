package dev.blockwright.serverrunner

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** A loopback RCON responder with the failure modes the client must survive. */
class FakeRconServer(
    private val password: String,
    private val handler: (String) -> String,
    private val chunkSize: Int = 4096,
    private val oversizedFrame: Boolean = false,
    private val silent: Boolean = false,
) : AutoCloseable {
    private var listener: ServerSocket? = null
    private val clients = CopyOnWriteArrayList<Socket>()
    val commands = CopyOnWriteArrayList<String>()

    val port: Int get() = listener!!.localPort

    fun start(port: Int = 0): FakeRconServer {
        listener = ServerSocket(port, 4, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true, name = "fake-rcon-accept") {
            try {
                while (true) {
                    val client = listener!!.accept()
                    clients += client
                    thread(isDaemon = true, name = "fake-rcon-client") { serve(client) }
                }
            } catch (_: IOException) {
            }
        }
        return this
    }

    private fun serve(client: Socket) {
        try {
            val input = client.getInputStream()
            val out = client.getOutputStream()
            val buffer = ByteArray(PAPER_READ)
            while (true) {
                val frame = readLikePaper(input, buffer) ?: return
                when (frame.type) {
                    RconFrame.AUTH -> {
                        val ok = String(frame.body, Charsets.UTF_8) == password
                        RconFrame(if (ok) frame.id else -1, 2, ByteArray(0)).writeTo(out)
                        if (!ok) return
                    }
                    RconFrame.EXEC -> exec(frame, out)
                    else -> if (!silent) RconFrame(frame.id, 0, "Unknown request ${Integer.toHexString(frame.type)}".toByteArray()).writeTo(out)
                }
            }
        } catch (_: IOException) {
        } catch (_: ServerRunnerException) {
        } finally {
            runCatching { client.close() }
        }
    }

    /**
     * Paper reads one packet per read (at most 1460 bytes) and drops the connection when the bytes read are not
     * exactly one packet; the short pause lets a client's back-to-back writes arrive together, as they can on a wire.
     */
    private fun readLikePaper(input: java.io.InputStream, buffer: ByteArray): RconFrame? {
        Thread.sleep(READ_PAUSE_MS)
        val n = input.read(buffer)
        if (n < 14) return null
        val bytes = ByteBuffer.wrap(buffer, 0, n).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.getInt() != n - 4) return null
        val id = bytes.getInt()
        val type = bytes.getInt()
        return RconFrame(id, type, buffer.copyOfRange(12, n - 2))
    }

    private fun exec(frame: RconFrame, out: java.io.OutputStream) {
        val command = String(frame.body, Charsets.UTF_8)
        commands += command
        if (silent) return
        if (oversizedFrame) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(20_000).array())
            out.flush()
            return
        }
        val bytes = handler(command).toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) RconFrame(frame.id, 0, bytes).writeTo(out)
        bytes.toList().chunked(chunkSize).forEach { RconFrame(frame.id, 0, it.toByteArray()).writeTo(out) }
    }

    private companion object {
        const val PAPER_READ = 1460
        const val READ_PAUSE_MS = 15L
    }

    override fun close() {
        runCatching { listener?.close() }
        clients.forEach { runCatching { it.close() } }
    }
}
