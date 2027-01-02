package dev.blockwright.cli

import java.nio.file.Files
import java.nio.file.Path

/**
 * Where the server of a run leaves its logs: `server/` of the report directory, else a temporary directory that
 * [finish] removes or names.
 */
internal class ServerLogs(private val reportDir: Path?, private val report: (String) -> Unit) {
    private var temporary: Path? = null

    @Synchronized
    fun directory(): Path = reportDir?.resolve("server")
        ?: temporary
        ?: Files.createTempDirectory("blockwright-server-logs-").also { temporary = it }

    /** Only the first call after [directory] does anything; a directory nothing was written to is never kept. */
    @Synchronized
    fun finish(keep: Boolean) {
        val directory = temporary ?: return
        temporary = null
        if (keep && directory.toFile().list()?.isNotEmpty() == true) {
            report("server log: ${directory.toAbsolutePath()}")
        } else {
            directory.toFile().deleteRecursively()
        }
    }
}
