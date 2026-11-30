package dev.blockwright.launcher.account

import java.io.IOException
import java.util.concurrent.TimeUnit

/** The real tools, with a time limit; stderr is discarded because a tool may echo what it was given. */
object SystemProcessRunner : ProcessRunner {
    private const val TIMEOUT_SECONDS = 15L
    private const val MAX_OUTPUT_BYTES = 16 * 1024

    override fun run(command: List<String>, stdin: String?): ProcessRunner.Result {
        val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            process.outputStream.use { out -> stdin?.let { out.write(it.toByteArray(Charsets.UTF_8)) } }
            val output = process.inputStream.readNBytes(MAX_OUTPUT_BYTES)
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw IOException("${command.first()} did not finish in time")
            return ProcessRunner.Result(process.exitValue(), String(output, Charsets.UTF_8))
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
}
