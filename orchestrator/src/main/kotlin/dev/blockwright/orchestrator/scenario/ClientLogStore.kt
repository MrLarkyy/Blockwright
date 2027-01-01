package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.pool.ClientHandle
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Where the logs of failed clients go: `client.log` or `client-<name>.log` in one directory, which is asked for and
 * created only when a log is kept.
 */
class ClientLogStore private constructor(private val directory: Lazy<Path>, private val prefix: String) {
    constructor(directory: () -> Path) : this(lazy(directory), "")

    private val taken = HashSet<String>()

    /** A store in the same directory whose files start with [name]. */
    internal fun prefixed(name: String) = ClientLogStore(directory, "$name-")

    /** Null when no client process was ever started, so there is no log to speak of. */
    internal fun keep(client: String?, handle: ClientHandle): KeptLog? {
        if (!handle.hasClient) return null
        return try {
            // Not createDirectories alone: it refuses a link to a directory, which a report directory may be.
            val parent = directory.value.also { if (!Files.isDirectory(it)) Files.createDirectories(it) }
            val target = parent.resolve(fileName(client))
            KeptLog(client, target).takeIf { handle.keepLog(target) }
        } catch (_: IOException) {
            KeptLog(client, null)
        }
    }

    /** Client names that differ only in case would share a file on Windows. */
    private fun fileName(client: String?): String {
        val stem = prefix + "client" + client?.let { "-" + RunEvidence.fileSafe(it) }.orEmpty()
        var name = "$stem.log"
        var number = 2
        while (!taken.add(name.lowercase())) name = "$stem-${number++}.log"
        return name
    }
}
