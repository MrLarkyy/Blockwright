package dev.blockwright.launcher.launch

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/** Copies a client's console log for keeping: every secret becomes `***`, and only the end of a huge log is kept. */
object ConsoleLogCopy {
    const val MAX_BYTES = 10L * 1024 * 1024
    private const val MASK = "***"
    private const val CUT_NOTICE = "[the start of this log was cut: only its end is kept]"

    /** Writes [source] to [target]; above [maxBytes] only the full lines of the last [maxBytes] follow one notice line. */
    fun copy(source: Path, target: Path, secrets: Collection<String>, maxBytes: Long = MAX_BYTES) {
        val hidden = secrets.filter { it.isNotBlank() }
        val excess = Files.size(source) - maxBytes
        Files.newInputStream(source).buffered().use { input ->
            // From one byte early, so a tail that already starts on a line keeps that line.
            if (excess > 0) skipPastLineEnd(input, excess - 1)
            Files.newBufferedWriter(target).use { out ->
                if (excess > 0) out.appendLine(CUT_NOTICE)
                input.bufferedReader().forEachLine { line ->
                    out.appendLine(hidden.fold(line) { text, secret -> text.replace(secret, MASK) })
                }
            }
        }
    }

    private fun skipPastLineEnd(input: InputStream, offset: Long) {
        input.skipNBytes(offset)
        do {
            val byte = input.read()
        } while (byte >= 0 && byte != '\n'.code)
    }
}
