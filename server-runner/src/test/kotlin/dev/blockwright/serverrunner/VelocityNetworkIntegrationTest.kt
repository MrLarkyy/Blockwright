package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.time.Duration.Companion.seconds

/**
 * Downloads and starts a real Velocity proxy with two real Paper backends. Runs only in `integrationTest` and only
 * with the user's explicit `-Pblockwright.acceptEula=true`; otherwise it is reported as skipped, never as passed.
 */
@Tag("integration")
class VelocityNetworkIntegrationTest {
    private val cacheRoot: Path = System.getProperty("blockwright.it.cacheDir")?.let(Path::of) ?: Path.of("build", "blockwright-cache")
    private val artefacts: Path = Path.of("build", "blockwright-artifacts", "network")

    @Test
    fun realNetworkLoadsAProxyPluginKeepsTheSecretOutOfTheLogsAndStopsTogether(@TempDir work: Path) {
        assumeTrue(System.getProperty("blockwright.acceptEula") == "true", "the Minecraft EULA was not accepted with -Pblockwright.acceptEula=true")
        val config = NetworkRunConfig(
            ProxyRunConfig(
                version = VELOCITY_VERSION,
                build = VELOCITY_BUILD,
                plugins = listOf(probePlugin(work)),
                cacheRoot = cacheRoot,
                artifactDir = artefacts.resolve("proxy"),
            ),
            listOf(backend("first"), backend("second")),
        )

        val network = VelocityNetworkRunner().start(config)
        val pids: List<Long>
        val runDirs: List<Path>
        val secret: String
        val backendForwarding: List<String>
        val backendMetrics: List<List<String>>
        val result = try {
            backendMetrics = network.backends.values.map { Files.readAllLines(it.runDir.resolve("plugins").resolve("bStats").resolve("config.yml")) }
            pids = listOf(network.proxy.pid) + network.backends.values.map { it.pid }
            runDirs = listOf(network.proxy.runDir) + network.backends.values.map { it.runDir }
            secret = Files.readString(network.proxy.runDir.resolve("forwarding.secret"))
            // Read after Paper loaded (and rewrote) its configuration.
            backendForwarding = network.backends.values.map { Files.readString(it.runDir.resolve("config").resolve("paper-global.yml")) }
            network.stop()
        } finally {
            network.stop()
        }

        backendForwarding.forEach { assertTrue(secret in it, "a backend lost the forwarding secret on load") }
        backendMetrics.forEach { assertTrue("enabled: false" in it, "a backend switched its metrics on: $it") }
        val ends = listOf(result.proxy) + result.backends.values
        assertEquals(listOf(0, 0, 0), ends.map { it.exitCode })
        assertEquals(listOf(false, false, false), ends.map { it.forcedKill })
        pids.forEach { assertFalse(FakeServers.isAlive(it)) }
        runDirs.forEach { assertFalse(Files.exists(it), "$it was left behind") }
        val proxyConsole = Files.readString(result.proxy.consoleLog)
        assertTrue("blockwright-probe-loaded" in proxyConsole)
        assertFalse("bStats" in proxyConsole, "the proxy started with metrics on")
        val logs = ends.flatMap { listOf(it.consoleLog, checkNotNull(it.latestLog)) }
        logs.forEach { assertFalse(secret in Files.readString(it), "$it contains the forwarding secret") }
    }

    private fun backend(name: String) = NetworkBackend(
        name,
        ServerRunConfig(
            version = PAPER_VERSION,
            build = PAPER_BUILD,
            cacheRoot = cacheRoot,
            artifactDir = artefacts.resolve(name),
            acceptEula = true,
            readyTimeout = 180.seconds,
        ),
    )

    private fun probePlugin(dir: Path): Path {
        val type = ProbeProxyPlugin::class.java
        val entry = type.name.replace('.', '/') + ".class"
        val jar = dir.resolve("probe.jar")
        JarOutputStream(Files.newOutputStream(jar)).use { out ->
            out.putNextEntry(JarEntry("velocity-plugin.json"))
            out.write("""{"id":"blockwright-probe","version":"1.0","main":"${type.name}"}""".toByteArray())
            out.putNextEntry(JarEntry(entry))
            checkNotNull(type.classLoader.getResourceAsStream(entry)).use { it.copyTo(out) }
        }
        return jar
    }

    private companion object {
        const val VELOCITY_VERSION = "4.4.1"
        const val VELOCITY_BUILD = 1
        const val PAPER_VERSION = "26.3"
        const val PAPER_BUILD = 262
    }
}
