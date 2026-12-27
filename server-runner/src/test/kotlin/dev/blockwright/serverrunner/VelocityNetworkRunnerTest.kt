package dev.blockwright.serverrunner

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Duration.Companion.seconds

class VelocityNetworkRunnerTest {
    @TempDir
    lateinit var temp: Path

    private val fixtures = mutableListOf<NetworkFixture>()

    private fun fixture(backendModes: List<String> = listOf("ready", "ready"), proxyMode: String = "velocity") =
        NetworkFixture(temp, backendModes, proxyMode).also { fixtures += it }

    @AfterEach
    fun cleanup() = fixtures.forEach { it.close() }

    @Test
    fun missingEulaOnTheSecondBackendRefusesBeforeAnyRequestFileOrProcess() {
        val fixture = fixture()

        assertThrows(EulaNotAcceptedException::class.java) { fixture.start(fixture.config(acceptEula = listOf(true, false))) }

        assertEquals(0, fixture.resolves.get())
        assertEquals(0, fixture.server.totalRequests())
        assertEquals(emptyList<Path>(), fixture.runDirsCreated)
        assertEquals(emptyList<Path>(), fixture.eulaWrites)
        assertEquals(emptyList<String>(), fixture.launches)
    }

    @Test
    fun paperPluginForTheProxyRefusesBeforeAnythingStarts() {
        val fixture = fixture()
        val plugin = temp.resolve("paper.jar")
        ZipOutputStream(Files.newOutputStream(plugin)).use { zip ->
            zip.putNextEntry(ZipEntry("plugin.yml"))
            zip.closeEntry()
        }

        val failure = assertThrows(ServerRunnerException::class.java) { fixture.start(fixture.config(proxyPlugins = listOf(plugin))) }

        assertTrue(failure.message.orEmpty().contains("not a Velocity plugin"), failure.message)
        assertEquals(0, fixture.resolves.get())
        assertEquals(0, fixture.server.totalRequests())
        assertEquals(emptyList<Path>(), fixture.runDirsCreated)
        assertEquals(emptyList<String>(), fixture.launches)
    }

    @Test
    fun backendsStartInListOrderBeforeTheProxyAndTheProxyStopsFirst() {
        val fixture = fixture()

        val network = fixture.start()
        network.stop()

        assertEquals(listOf("backend-0", "backend-1", "proxy-0"), fixture.launches)
        assertEquals(listOf("proxy-0", "backend-1", "backend-0"), fixture.stops())
    }

    @Test
    fun stoppingEndsEveryMemberAndRemovesEveryRunDir() {
        val fixture = fixture()
        val network = fixture.start()

        val result = network.stop()

        assertEquals(listOf("server0", "server1"), result.backends.keys.toList())
        assertEquals(network.backend("server1").runDir, result.backends.getValue("server1").runDir)
        assertEquals(0, result.proxy.exitCode)
        assertEquals(emptyList<Long>(), fixture.alive())
        assertEquals(emptyList<Path>(), fixture.remainingRunDirs())
        assertSame(result, network.stop())
    }

    @Test
    fun proxyThatNeverGetsReadyLeavesNothingRunning() {
        val fixture = fixture(proxyMode = "never-ready")

        val failure = assertThrows(ServerStartException::class.java) {
            fixture.start(fixture.config(proxyReadyTimeout = 3.seconds, stopTimeout = 1.seconds))
        }

        assertTrue(failure.message.orEmpty().contains("Velocity proxy did not report ready"), failure.message)
        assertEquals(3, fixture.processes.size)
        assertEquals(emptyList<Long>(), fixture.alive())
        assertEquals(emptyList<Path>(), fixture.remainingRunDirs())
    }

    @Test
    @Timeout(60)
    fun proxyThatCannotBindItsPortFailsTheStartWithoutWaitingForATimeout() {
        val fixture = fixture(proxyMode = "velocity-bind-fails")

        val failure = assertThrows(ServerStartException::class.java) {
            fixture.start(fixture.config(proxyReadyTimeout = 600.seconds, stopTimeout = 600.seconds))
        }

        assertTrue(failure.message.orEmpty().contains("Can't bind to"), failure.message)
        assertEquals(emptyList<Long>(), fixture.alive())
        assertEquals(emptyList<Path>(), fixture.remainingRunDirs())
    }

    @Test
    fun proxyThatCannotBeObtainedStartsNoBackend() {
        val fixture = NetworkFixture(temp, proxyResolvable = false).also { fixtures += it }

        assertThrows(ServerRunnerException::class.java) { fixture.start() }

        assertEquals(emptyList<String>(), fixture.launches)
    }

    @Test
    fun backendExitingEarlyStopsTheOnesAlreadyStarted() {
        val fixture = fixture(backendModes = listOf("ready", "exit-early"))

        val failure = assertThrows(ServerStartException::class.java) { fixture.start() }

        assertTrue(failure.message.orEmpty().contains("exited with code 3"), failure.message)
        assertEquals(listOf("backend-0", "backend-1"), fixture.launches)
        assertEquals(emptyList<Long>(), fixture.alive())
        assertEquals(emptyList<Path>(), fixture.remainingRunDirs())
    }

    @Test
    fun interruptedStartKillsEveryStartedMemberAndKeepsTheInterrupt() {
        val fixture = fixture(backendModes = listOf("ready", "never-ready"))
        fixture.onLaunch = { launched -> if (launched == 2) Thread.currentThread().interrupt() }

        assertThrows(InterruptedException::class.java) { fixture.start(fixture.config(stopTimeout = 2.seconds)) }

        assertTrue(Thread.interrupted())
        assertEquals(2, fixture.processes.size)
        assertEquals(emptyList<Long>(), fixture.alive())
        assertEquals(emptyList<Path>(), fixture.remainingRunDirs())
    }

    @Test
    fun interruptedStopStillEndsEveryMemberAndKeepsTheInterrupt() {
        val fixture = fixture()
        val network = fixture.start()

        Thread.currentThread().interrupt()
        network.stop()

        assertTrue(Thread.interrupted())
        assertEquals(emptyList<Long>(), fixture.alive())
        assertEquals(emptyList<Path>(), fixture.remainingRunDirs())
    }

    @Test
    fun memberFailingToStopDoesNotKeepTheOthersRunning() {
        val stopped = mutableListOf<String>()
        val first = IllegalStateException("proxy")
        val second = IllegalStateException("backend")

        val thrown = assertThrows(IllegalStateException::class.java) {
            ServerNetwork.stopAll(listOf({ throw first }, { stopped.add("a") }, { throw second }, { stopped.add("b") }))
        }

        assertSame(first, thrown)
        assertEquals(listOf<Throwable>(second), thrown.suppressed.toList())
        assertEquals(listOf("a", "b"), stopped)
    }

    @Test
    fun everyStartSharesOneSecretAcrossItsMembersAndTheNextUsesAnother() {
        val fixture = fixture()

        val first = fixture.start()
        val firstSecrets = secretsOf(first)
        first.stop()
        val secondSecrets = secretsOf(fixture.start())

        assertEquals(1, firstSecrets.distinct().size)
        assertEquals(1, secondSecrets.distinct().size)
        assertNotEquals(firstSecrets.first(), secondSecrets.first())
    }

    @Test
    fun failedStartDoesNotPutTheSecretIntoItsMessage() {
        val fixture = fixture(proxyMode = "exit-early")

        val failure = assertThrows(ServerStartException::class.java) { fixture.start(fixture.config(keepProxyRunDir = true)) }

        val secret = Files.readString(temp.resolve("proxy-0").resolve("forwarding.secret"))
        assertFalse(failure.stackTraceToString().contains(secret))
    }

    /** The proxy's secret, then each backend's, as the servers would read them from their run directories. */
    private fun secretsOf(network: ServerNetwork): List<String> =
        listOf(Files.readString(network.proxy.runDir.resolve("forwarding.secret"))) +
            network.backends.values.map { backend ->
                Regex("secret: \"(.*)\"").find(Files.readString(backend.runDir.resolve("config").resolve("paper-global.yml")))!!.groupValues[1]
            }
}
