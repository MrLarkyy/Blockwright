package dev.blockwright.cli

import java.nio.file.Path

/** Where the distribution keeps its agent: `agent/blockwright-agent.jar` beside `lib/`. */
object InstalledAgent {
    fun path(): Path {
        val lib = Path.of(InstalledAgent::class.java.protectionDomain.codeSource.location.toURI()).parent
        return lib.resolveSibling("agent").resolve("blockwright-agent.jar")
    }
}
