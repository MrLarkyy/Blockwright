package dev.blockwright.serverrunner

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A bounded client for the test server's loopback RCON: lazy connect that retries while the server is still
 * opening the port, one call at a time, a read timeout, and a size cap on what a response may keep. A response of
 * several packets is read up to a trailing marker request, so its end is known without guessing from sizes.
 */
class RconClient(
    private val endpoint: RconEndpoint,
    private val connectTimeout: Duration = 10.seconds,
    private val readTimeout: Duration = 10.seconds,
) : AutoCloseable {
    @Volatile private var socket: Socket? = null
    private var nextId = 1

    @Volatile private var closed = false

    @Synchronized
    fun execute(command: String): RconResponse {
        ensureOpen()
        val connection = socket ?: connect()
        return try {
            exchange(connection.getInputStream(), connection.getOutputStream(), command)
        } catch (e: IOException) {
            drop()
            throw ServerRunnerException("the RCON connection failed: ${e.message}", e)
        } catch (e: ServerRunnerException) {
            drop()
            throw e
        }
    }

    /** Not synchronized: closing the socket is what ends a call blocked in a read. */
    override fun close() {
        closed = true
        drop()
    }

    override fun toString(): String = "RconClient($endpoint)"

    private fun exchange(input: InputStream, out: OutputStream, command: String): RconResponse {
        val id = nextId()
        val marker = nextId()
        RconFrame(id, RconFrame.EXEC, command.toByteArray(Charsets.UTF_8)).writeTo(out)
        val kept = ByteArrayOutputStream()
        var seen = 0
        var markerSent = false
        while (true) {
            val frame = RconFrame.read(input)
            if (frame.id == marker) break
            if (frame.id != id) throw ServerRunnerException("the RCON server answered an unexpected request")
            seen += frame.body.size
            if (seen > DRAIN_LIMIT) throw ServerRunnerException("the RCON response is larger than $DRAIN_LIMIT bytes")
            val room = MAX_OUTPUT - kept.size()
            if (room > 0) kept.write(frame.body, 0, minOf(room, frame.body.size))
            // Paper reads one packet per read and closes on a mismatch: the marker goes out only once the server
            // has answered the command, never in the same write.
            if (!markerSent) {
                RconFrame(marker, RconFrame.MARKER, ByteArray(0)).writeTo(out)
                markerSent = true
            }
        }
        return RconResponse(kept.toString(Charsets.UTF_8), seen > MAX_OUTPUT)
    }

    private fun connect(): Socket {
        val deadline = System.nanoTime() + connectTimeout.inWholeNanoseconds
        var last: IOException? = null
        while (true) {
            ensureOpen()
            val candidate = Socket()
            try {
                candidate.soTimeout = readTimeout.inWholeMilliseconds.toInt()
                candidate.connect(InetSocketAddress(InetAddress.getByName(LOOPBACK), endpoint.port), CONNECT_ATTEMPT_MS)
                authenticate(candidate)
                socket = candidate
                if (closed) drop()
                return candidate
            } catch (e: ServerRunnerException) {
                runCatching { candidate.close() }
                throw e
            } catch (e: IOException) {
                runCatching { candidate.close() }
                last = e
            }
            if (System.nanoTime() >= deadline) {
                throw ServerRunnerException("the RCON port ${endpoint.port} did not accept a connection within $connectTimeout", last)
            }
            Thread.sleep(RETRY_MS)
        }
    }

    private fun authenticate(candidate: Socket) {
        val id = nextId()
        try {
            RconFrame(id, RconFrame.AUTH, endpoint.password().toByteArray(Charsets.UTF_8)).writeTo(candidate.getOutputStream())
            val reply = RconFrame.read(candidate.getInputStream())
            if (reply.id != id) throw ServerRunnerException("the RCON server refused the password")
        } catch (e: SocketTimeoutException) {
            throw ServerRunnerException("the RCON server did not answer the login", e)
        }
    }

    private fun ensureOpen() {
        if (closed) throw ServerRunnerException("the RCON client is closed")
    }

    private fun nextId(): Int = nextId++.also { if (nextId < 0) nextId = 1 }

    private fun drop() {
        socket?.let { runCatching { it.close() } }
        socket = null
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
        const val MAX_OUTPUT = 64 * 1024
        const val DRAIN_LIMIT = 1024 * 1024
        const val CONNECT_ATTEMPT_MS = 1_000
        const val RETRY_MS = 100L
    }
}
