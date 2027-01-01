package dev.blockwright.launcher.launch

import dev.blockwright.launcher.FakeTransport
import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.Downloader
import dev.blockwright.launcher.download.Sha1
import dev.blockwright.launcher.launch.fabric.FabricArtifact
import dev.blockwright.launcher.launch.fabric.FabricRuntime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.listDirectoryEntries

/** Every refusal happens before a download, a file or a process: nothing is started and nothing is left behind. */
class ClientLauncherTest {
    @TempDir lateinit var dir: Path

    private val starts = AtomicInteger()
    private val fabricLoads = AtomicInteger()
    private val transport = FakeTransport()

    private fun launcher() = ClientLauncher(
        CacheLayout(dir.resolve("cache")),
        Downloader(transport, DownloadPolicy()) {},
        starter = { _, _, _ -> starts.incrementAndGet(); error("must not start") },
        fabric = { fabricLoads.incrementAndGet(); error("must not download") },
    )

    private fun config(agent: Path = LaunchFixtures.agentJar(dir), username: String = "bwlogic", java: Path? = null) =
        ClientLaunchConfig(LaunchFixtures.version(dir), agent, LaunchProfile.LOGIC, "127.0.0.1", 25565, username, dir.resolve("out"), javaExecutable = java)

    private fun launcherWith(cache: CacheLayout, jar: ByteArray, starter: ClientProcessStarter) = ClientLauncher(
        cache,
        Downloader(transport, DownloadPolicy()) {},
        starter = starter,
        fabric = { FabricRuntime("0.20.1", listOf(FabricArtifact("a:b:1", Sha1.of(jar), jar.size.toLong(), "https://maven.fabricmc.net/"))) },
    )

    private fun assertNothingStarted() {
        assertEquals(0, starts.get())
        assertEquals(0, fabricLoads.get())
        assertEquals(0, transport.calls.size)
        assertTrue(Files.notExists(dir.resolve("out")))
    }

    @Test
    fun refusesAnInvalidUsername() {
        assertThrows<LaunchException> { launcher().launch(config(username = "no spaces")) }
        assertNothingStarted()
    }

    @Test
    fun refusesAnAgentBuiltForAnotherVersion() {
        val error = assertThrows<LaunchException> { launcher().launch(config(agent = LaunchFixtures.agentJar(dir, minecraft = "26.2"))) }
        assertTrue("26.2" in error.message!!, error.message)
        assertNothingStarted()
    }

    @Test
    fun `a version with legacy natives is refused instead of started without them`() {
        val legacy = config().let { it.copy(version = it.version.copy(legacyNatives = true)) }

        val error = assertThrows<LaunchException> { launcher().launch(legacy) }

        assertTrue("legacy natives" in error.message!!, error.message)
        assertNothingStarted()
    }

    @Test
    fun refusesAJvmOlderThanTheVersionNeeds() {
        val home = Files.createDirectories(dir.resolve("jdk21/bin")).parent
        Files.writeString(home.resolve("release"), "JAVA_VERSION=\"21.0.1\"\n")
        val error = assertThrows<LaunchException> { launcher().launch(config(java = JavaRuntime.executableIn(home))) }
        assertTrue("needs Java 25" in error.message!!, error.message)
        assertNothingStarted()
    }

    @Test
    fun aProcessThatCannotStartLeavesNoRunDirectory() {
        val jar = "loader".toByteArray()
        val cache = CacheLayout(dir.resolve("cache"))
        Files.createDirectories(cache.library("a/b/1/b-1.jar").parent)
        Files.write(cache.library("a/b/1/b-1.jar"), jar)
        LaunchFixtures.version(dir).classpath.forEach { Files.createDirectories(it.parent); Files.write(it, ByteArray(1)) }
        val launcher = launcherWith(cache, jar) { _, _, _ -> starts.incrementAndGet(); throw java.io.IOException("cannot start") }
        val before = runDirs()

        assertThrows<java.io.IOException> { launcher.launch(config()) }

        assertEquals(1, starts.get())
        assertEquals(0, transport.calls.size)
        assertEquals(emptySet<Path>(), runDirs() - before)
    }

    @Test
    fun theControlTokenReachesTheClientOnlyThroughItsEnvironment() {
        val jar = "loader".toByteArray()
        val cache = CacheLayout(dir.resolve("cache"))
        Files.createDirectories(cache.library("a/b/1/b-1.jar").parent)
        Files.write(cache.library("a/b/1/b-1.jar"), jar)
        LaunchFixtures.version(dir).classpath.forEach { Files.createDirectories(it.parent); Files.write(it, ByteArray(1)) }
        val token = ControlEndpoint.newToken()
        var environment: Map<String, String> = emptyMap()
        var commandText = ""
        val launcher = launcherWith(cache, jar) { command, workDir, env ->
            environment = env
            commandText = (command + Files.readAllLines(workDir.resolve("client.args"))).joinToString(" ")
            throw java.io.IOException("stop here")
        }
        val control = ControlEndpoint(java.net.URI("ws://127.0.0.1:4711/agent"), token)

        assertThrows<java.io.IOException> { launcher.launch(config().copy(control = control)) }

        assertEquals(mapOf("BLOCKWRIGHT_CONTROL_TOKEN" to token), environment)
        assertTrue("-Dblockwright.control.url=ws://127.0.0.1:4711/agent" in commandText, commandText)
        assertFalse(token in commandText)
    }

    @Test
    fun aMicrosoftTokenReachesTheClientOnlyThroughItsEnvironment() {
        val jar = "loader".toByteArray()
        val cache = CacheLayout(dir.resolve("cache"))
        Files.createDirectories(cache.library("a/b/1/b-1.jar").parent)
        Files.write(cache.library("a/b/1/b-1.jar"), jar)
        LaunchFixtures.version(dir).classpath.forEach { Files.createDirectories(it.parent); Files.write(it, ByteArray(1)) }
        val canary = "token-canary-9f3a"
        var environment: Map<String, String> = emptyMap()
        var commandText = ""
        val launcher = launcherWith(cache, jar) { command, workDir, env ->
            environment = env
            commandText = (command + Files.readAllLines(workDir.resolve("client.args"))).joinToString(" ")
            throw java.io.IOException("stop here")
        }
        val online = OnlineAccess(java.util.UUID.fromString("01234567-89ab-cdef-0123-456789abcdef"), Secret(canary))

        assertThrows<java.io.IOException> { launcher.launch(config(username = "Steve_01").copy(online = online)) }

        assertEquals(mapOf("BLOCKWRIGHT_ACCESS_TOKEN" to canary), environment)
        assertFalse(canary in commandText)
        assertTrue("-Dblockwright.identity=microsoft" in commandText, commandText)
    }

    @Test
    fun aMicrosoftClientCannotKeepItsRunDirectory() {
        val online = OnlineAccess(java.util.UUID.randomUUID(), Secret("t"))
        assertThrows<LaunchException> { launcher().launch(config().copy(online = online, keepRunDir = true)) }
        assertNothingStarted()
    }

    @Test
    fun `two launches of one version unpack native libraries into their own run directories`() {
        val jar = "loader".toByteArray()
        val cache = CacheLayout(dir.resolve("cache"))
        Files.createDirectories(cache.library("a/b/1/b-1.jar").parent)
        Files.write(cache.library("a/b/1/b-1.jar"), jar)
        LaunchFixtures.version(dir).classpath.forEach { Files.createDirectories(it.parent); Files.write(it, ByteArray(1)) }
        val runs = mutableListOf<Path>()
        val libraryPaths = mutableListOf<Path>()
        val launcher = launcherWith(cache, jar) { _, workDir, _ ->
            runs.add(workDir)
            libraryPaths.add(libraryPath(workDir))
            assertTrue(Files.isDirectory(workDir.resolve("natives")))
            throw java.io.IOException("stop here")
        }

        assertThrows<java.io.IOException> { launcher.launch(config()) }
        assertThrows<java.io.IOException> { launcher.launch(config()) }

        assertEquals(runs.map { it.resolve("natives/java") }, libraryPaths)
        assertNotEquals(libraryPaths[0], libraryPaths[1])
    }

    /** `java.library.path` as the argument file carries it: one quoted argument with escaped backslashes. */
    private fun libraryPath(runDir: Path): Path {
        val line = Files.readAllLines(runDir.resolve("client.args")).single { it.startsWith("\"-Djava.library.path=") }
        return Path.of(line.removeSurrounding("\"").substringAfter('=').replace("\\\\", "\\"))
    }

    @Test
    fun aClientWithoutControlGetsNoControlEnvironment() {
        val jar = "loader".toByteArray()
        val cache = CacheLayout(dir.resolve("cache"))
        Files.createDirectories(cache.library("a/b/1/b-1.jar").parent)
        Files.write(cache.library("a/b/1/b-1.jar"), jar)
        LaunchFixtures.version(dir).classpath.forEach { Files.createDirectories(it.parent); Files.write(it, ByteArray(1)) }
        var environment: Map<String, String>? = null
        val launcher = launcherWith(cache, jar) { _, _, env -> environment = env; throw java.io.IOException("stop here") }

        assertThrows<java.io.IOException> { launcher.launch(config()) }

        assertEquals(emptyMap<String, String>(), environment)
    }

    @Test
    fun prepareDownloadsTheFabricRuntimeSoATimedLaunchOnlyVerifiesIt() {
        val jar = "loader".toByteArray()
        val runtime = FabricRuntime("0.20.1", listOf(FabricArtifact("a:b:1", Sha1.of(jar), jar.size.toLong(), "https://maven.fabricmc.net/")))
        transport.put(runtime.artifacts.single().uri, jar)
        LaunchFixtures.version(dir).classpath.forEach { Files.createDirectories(it.parent); Files.write(it, ByteArray(1)) }
        val cache = CacheLayout(dir.resolve("cache"))
        val launcher = ClientLauncher(
            cache,
            Downloader(transport, DownloadPolicy()) {},
            starter = { _, _, _ -> starts.incrementAndGet(); throw java.io.IOException("cannot start") },
            fabric = { runtime },
        )

        assertEquals(listOf(cache.library("a/b/1/b-1.jar")), launcher.prepare())
        assertEquals(1, transport.calls.size)

        assertThrows<java.io.IOException> { launcher.launch(config()) }
        assertEquals(1, starts.get())
        assertEquals(1, transport.calls.size, "the launch downloaded again")
    }

    private fun runDirs(): Set<Path> =
        Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("${RunDirectory.PREFIX}*").toSet()
}
