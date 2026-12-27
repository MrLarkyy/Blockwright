package dev.blockwright.serverrunner

import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The Velocity proxy of a test network. Velocity has no EULA; the gate is on the backends. [javaExecutable] null
 * means the runner's own Java.
 */
data class ProxyRunConfig(
    val version: String,
    val build: Int? = null,
    val plugins: List<Path> = emptyList(),
    val cacheRoot: Path,
    val artifactDir: Path,
    val javaExecutable: Path? = null,
    val maxHeap: String = "512M",
    val port: Int? = null,
    val readyTimeout: Duration = 180.seconds,
    val stopTimeout: Duration = 30.seconds,
    val keepRunDir: Boolean = false,
) {
    init {
        PaperBuild.requireVersion(version)
        build?.let(PaperBuild::requireBuild)
        HeapSize.requireValid(maxHeap)
        port?.let { require(it in 1..65535) { "invalid port $it" } }
        require(readyTimeout.isPositive() && stopTimeout.isPositive()) { "timeouts must be positive" }
    }
}
