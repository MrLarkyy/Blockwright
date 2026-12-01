package dev.blockwright.orchestrator.api

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A loopback server for one synthetic resource pack (our own `pack.mcmeta`, nothing from the game); [serve] can swap the bytes. */
class PackHttpServer : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

    val pack: ByteArray = syntheticPack()
    val sha1: String = hex(MessageDigest.getInstance("SHA-1").digest(pack))
    val url: String get() = "http://127.0.0.1:${server.address.port}/pack.zip"

    @Volatile
    private var served: ByteArray = pack

    @Volatile
    var requests: Int = 0
        private set

    init {
        server.createContext("/pack.zip") { exchange ->
            requests++
            val bytes = served
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    fun serve(bytes: ByteArray) {
        served = bytes
    }

    override fun close() = server.stop(0)

    private companion object {
        fun syntheticPack(): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("pack.mcmeta"))
                zip.write("""{"pack":{"pack_format":1,"description":"blockwright integration test pack"}}""".toByteArray())
                zip.closeEntry()
            }
            return out.toByteArray()
        }

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    }
}
