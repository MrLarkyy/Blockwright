package dev.blockwright.serverrunner

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/** Switches off Paper's bStats reports for a test server: `plugins/bStats/config.yml` in its run directory. */
internal object PaperMetricsFile {
    fun write(runDir: Path) {
        val bStats = Files.createDirectories(runDir.resolve("plugins").resolve("bStats"))
        // Without a serverUuid Paper takes the file as new and saves its own defaults into it.
        Files.writeString(bStats.resolve("config.yml"), "enabled: false\nserverUuid: ${UUID.randomUUID()}\nlogFailedRequests: false\n")
    }
}
