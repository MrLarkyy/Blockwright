package dev.blockwright.orchestrator.api

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Stands in for an online-mode server on loopback: it reads the handshake and Login Start of a client and answers
 * with an Encryption Request that asks it to authenticate, then keeps the connection open until the client leaves.
 * Real Paper servers in the tests stay offline; this is the only way to see a client refuse a join.
 */
class OnlineLoginStub : AutoCloseable {
    private val socket = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val workers = Executors.newCachedThreadPool { runnable -> Thread(runnable, "online-login-stub").also { it.isDaemon = true } }
    private val publicKey = KeyPairGenerator.getInstance("RSA").apply { initialize(KEY_BITS) }.generateKeyPair().public.encoded
    private val names = CopyOnWriteArrayList<String>()

    val port: Int get() = socket.localPort

    /** The player names of the Login Start packets seen. */
    val loginNames: List<String> get() = names.toList()

    init {
        workers.execute {
            try {
                while (true) {
                    val client = socket.accept()
                    workers.execute { client.use(::serve) }
                }
            } catch (_: java.io.IOException) {
                // closed
            }
        }
    }

    private fun serve(client: Socket) {
        val input = DataInputStream(client.getInputStream().buffered())
        try {
            val handshake = packet(input)
            val intent = DataInputStream(handshake.inputStream()).run {
                varInt()
                varInt()
                string()
                readUnsignedShort()
                varInt()
            }
            if (intent != INTENT_LOGIN) return
            names += DataInputStream(packet(input).inputStream()).run {
                check(varInt() == LOGIN_START)
                string()
            }
            val body = ByteArrayOutputStream().also { buffer ->
                DataOutputStream(buffer).run {
                    writeVarInt(ENCRYPTION_REQUEST)
                    writeString("")
                    writeVarInt(publicKey.size)
                    write(publicKey)
                    writeVarInt(CHALLENGE.size)
                    write(CHALLENGE)
                    writeBoolean(true)
                }
            }.toByteArray()
            DataOutputStream(client.getOutputStream()).run { writeVarInt(body.size); write(body); flush() }
            while (input.read() >= 0) continue
        } catch (_: java.io.IOException) {
            // the client left
        }
    }

    private fun packet(input: DataInputStream): ByteArray {
        val length = input.varInt()
        require(length in 1..MAX_PACKET) { "packet of $length bytes" }
        return ByteArray(length).also { input.readFully(it) }
    }

    override fun close() {
        socket.close()
        workers.shutdownNow()
    }

    private fun DataInputStream.varInt(): Int = readVarInt(this)

    private fun DataInputStream.string(): String = String(ByteArray(varInt()).also { readFully(it) }, Charsets.UTF_8)

    private fun DataOutputStream.writeVarInt(value: Int) {
        var rest = value
        while (rest and 0x7F.inv() != 0) {
            write((rest and 0x7F) or 0x80)
            rest = rest ushr 7
        }
        write(rest)
    }

    private fun DataOutputStream.writeString(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeVarInt(bytes.size)
        write(bytes)
    }

    private companion object {
        const val KEY_BITS = 1024
        const val INTENT_LOGIN = 2
        const val LOGIN_START = 0
        const val ENCRYPTION_REQUEST = 1
        const val MAX_PACKET = 4096
        val CHALLENGE = byteArrayOf(1, 2, 3, 4)

        fun readVarInt(input: InputStream): Int {
            var result = 0
            var shift = 0
            while (true) {
                val b = input.read()
                if (b < 0) throw EOFException()
                result = result or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                require(shift < 35) { "varint too long" }
            }
        }
    }
}
