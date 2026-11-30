package dev.blockwright.orchestrator.api

import java.nio.file.Files
import java.nio.file.Path
import kotlin.streams.asSequence

/** Reads what the agents of the clients under an artefact root reported on their consoles. */
object ClientConsoleLogs {
    private val STOPPING = Regex("""state=stopping\b.*\bskinLookupsBlocked=(\d+)""")

    /** The skin lookups each client counted as blocked, read from its `stopping` status line (one entry per client that stopped). */
    fun skinLookupsBlocked(root: Path): List<Long> = Files.walk(root).use { paths ->
        paths.asSequence().filter { it.fileName.toString() == "console.log" && Files.isRegularFile(it) }.toList()
    }.mapNotNull { log -> Files.readAllLines(log, Charsets.UTF_8).firstNotNullOfOrNull { STOPPING.find(it)?.groupValues?.get(1)?.toLong() } }
}
