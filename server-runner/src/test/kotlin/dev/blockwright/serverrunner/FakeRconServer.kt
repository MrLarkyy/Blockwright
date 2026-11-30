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
            while (true) {
                val frame = RconFrame.read(input)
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

    private fun exec(frame: RconFrame, out: java.io.OutputStream) {
        val command = String(frame.body, Charsets.UTF_8)
        commands += command
        if (silent) return
        if (oversizedFrame) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(5000).array())
            out.flush()
            return
        }
        val bytes = handler(command).toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) RconFrame(frame.id, 0, bytes).writeTo(out)
        bytes.toList().chunked(chunkSize).forEach { RconFrame(frame.id, 0, it.toByteArray()).writeTo(out) }
    }

    override fun close() {
        runCatching { listener?.close() }
        clients.forEach { runCatching { it.close() } }
    }
}
