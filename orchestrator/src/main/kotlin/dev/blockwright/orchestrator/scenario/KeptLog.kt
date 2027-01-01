package dev.blockwright.orchestrator.scenario

import java.nio.file.Path

/** The console log kept of a failed [client] (null in a scenario without `clients`); [file] is null when it could not be written. */
data class KeptLog(val client: String?, val file: Path?)
