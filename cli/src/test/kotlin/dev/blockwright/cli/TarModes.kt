package dev.blockwright.cli

import java.io.DataInputStream
import java.io.InputStream
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import kotlin.io.path.inputStream

/** The unix mode of every regular file of a `.tar.gz` (ustar, GNU long names and pax paths), by entry path. */
internal object TarModes {
    private const val BLOCK = 512
    private const val NUL = '\u0000'

    fun read(archive: Path): Map<String, Int> =
        DataInputStream(GZIPInputStream(archive.inputStream().buffered())).use { entries(it) }

    private fun entries(stream: DataInputStream): Map<String, Int> {
        val modes = LinkedHashMap<String, Int>()
        var longName: String? = null
        while (true) {
            val header = ByteArray(BLOCK)
            if (!readBlock(stream, header) || header.all { it == 0.toByte() }) return modes
            val size = text(header, 124, 12).trim().toLong(8).toInt()
            val type = header[156].toInt().toChar()
            val body = ByteArray((size + BLOCK - 1) / BLOCK * BLOCK).also { stream.readFully(it) }
            when (type) {
                'L' -> longName = String(body, 0, size).trimEnd(NUL)
                'x' -> paxPath(String(body, 0, size))?.let { longName = it }
                '0', NUL -> {
                    val prefix = text(header, 345, 155)
                    val name = longName ?: if (prefix.isEmpty()) text(header, 0, 100) else "$prefix/${text(header, 0, 100)}"
                    modes[name] = text(header, 100, 8).trim().toInt(8)
                    longName = null
                }
            }
        }
    }

    private fun readBlock(stream: InputStream, into: ByteArray): Boolean {
        var read = 0
        while (read < into.size) {
            val n = stream.read(into, read, into.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun text(bytes: ByteArray, from: Int, length: Int): String =
        String(bytes, from, length, Charsets.UTF_8).substringBefore(NUL)

    private fun paxPath(records: String): String? =
        records.lines().firstNotNullOfOrNull { line -> line.substringAfter(' ', "").takeIf { it.startsWith("path=") }?.removePrefix("path=") }
}
