package dev.blockwright.launcher.account

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The real tools, with one deadline for the whole run; stderr is discarded because a tool may echo what it was given.
 * stdout is read on its own thread so a tool that holds it open (a keyring unlock prompt) still times out.
 */
class SystemProcessRunner(private val timeout: Duration = Duration.ofSeconds(15)) : ProcessRunner {
    override fun run(command: List<String>, stdin: String?): ProcessRunner.Result {
        val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val output = ByteArrayOutputStream()
        val reader = Thread({ drain(process, output) }, "process-output").apply { isDaemon = true }
        try {
            reader.start()
            process.outputStream.use { out -> stdin?.let { out.write(it.toByteArray(Charsets.UTF_8)) } }
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) throw IOException("${command.first()} did not finish in time")
            reader.join(timeout.toMillis())
            return ProcessRunner.Result(process.exitValue(), String(synchronized(output) { output.toByteArray() }, Charsets.UTF_8))
        } finally {
            if (process.isAlive) process.destroyForcibly()
            reader.join(JOIN_MILLIS)
        }
    }

    private fun drain(process: Process, output: ByteArrayOutputStream) {
        val chunk = ByteArray(1024)
        try {
            process.inputStream.use { input ->
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    synchronized(output) { output.write(chunk, 0, minOf(n, MAX_OUTPUT_BYTES - output.size())) }
                }
            }
        } catch (_: IOException) {
            // the process was killed or closed its output: what was read stands
        }
    }

    companion object : ProcessRunner by SystemProcessRunner() {
        private const val MAX_OUTPUT_BYTES = 16 * 1024
        private const val JOIN_MILLIS = 2_000L
    }
}
