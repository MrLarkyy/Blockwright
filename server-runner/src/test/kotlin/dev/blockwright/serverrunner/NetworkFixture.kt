package dev.blockwright.serverrunner

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A [VelocityNetworkRunner] on the doubles of [RunnerFixture]: synthetic jars over local HTTP and [FakePaperServer]
 * processes, one mode per backend (in start order) and one for the proxy. Run directories are `backend-N` and
 * `proxy-N`; [stops] lists them in the order their fake took its stop command.
 */
class NetworkFixture(
    private val temp: Path,
    private val backendModes: List<String> = listOf("ready", "ready"),
    private val proxyMode: String = "velocity",
    private val proxyResolvable: Boolean = true,
) : AutoCloseable {
    val server = FixtureHttpServer()
    val resolves = AtomicInteger()
    val runDirsCreated = CopyOnWriteArrayList<Path>()
    val eulaWrites = CopyOnWriteArrayList<Path>()
    val launches = CopyOnWriteArrayList<String>()
    val processes = CopyOnWriteArrayList<Process>()

    /** Called after each launch with the number of processes launched so far. */
    var onLaunch: (Int) -> Unit = {}

    private val stopsLog = Files.createFile(temp.resolve("stops.log"))
    private val started = CopyOnWriteArrayList<ServerNetwork>()
    private val backendLaunches = AtomicInteger()
    private val jarBytes = "synthetic server jar".toByteArray()

    init {
        server.bytes("/server.jar", jarBytes)
    }

    private val source = PaperBuildSource { version, build ->
        resolves.incrementAndGet()
        if (!proxyResolvable && version == PROXY_VERSION) throw ServerRunnerException("no such proxy build")
        val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jarBytes))
        PaperBuild(version, build ?: 1, "STABLE", "server-$version.jar", sha, jarBytes.size.toLong(), server.uri("/server.jar").toString(), 25)
    }

    // Only the Paper command ends with --nogui.
    private val launcher = ProcessLauncher { command, workDir ->
        val mode = if ("--nogui" in command) backendModes[backendLaunches.getAndIncrement() % backendModes.size] else proxyMode
        launches += workDir.fileName.toString()
        JvmProcessLauncher().launch(FakeServers.command(mode), workDir).also {
            processes += it
            onLaunch(processes.size)
        }
    }

    private val backendRunner = PaperServerRunner(
        http = server.http,
        source = source,
        preparer = BundlerPreparer { _, _, _ -> FakeServers.command("prepare-ok") },
        launcher = launcher,
        eulaWriter = { eulaWrites.add(it) },
        runDirs = { runDir("backend") },
        sweep = {},
    )

    val runner = VelocityNetworkRunner(server.http, backendRunner, source, launcher) { runDir("proxy") }

    private fun runDir(kind: String): Path {
        val index = runDirsCreated.count { it.fileName.toString().startsWith(kind) }
        return Files.createDirectory(temp.resolve("$kind-$index")).also { runDirsCreated.add(it) }
    }

    fun config(
        acceptEula: List<Boolean> = listOf(true, true),
        proxyPlugins: List<Path> = emptyList(),
        proxyReadyTimeout: Duration = 60.seconds,
        stopTimeout: Duration = 10.seconds,
        keepProxyRunDir: Boolean = false,
    ) = NetworkRunConfig(
        ProxyRunConfig(
            version = PROXY_VERSION,
            build = 1,
            plugins = proxyPlugins,
            cacheRoot = temp.resolve("cache"),
            artifactDir = temp.resolve("artefacts").resolve("proxy"),
            readyTimeout = proxyReadyTimeout,
            stopTimeout = stopTimeout,
            keepRunDir = keepProxyRunDir,
        ),
        acceptEula.mapIndexed { index, accepted ->
            NetworkBackend(
                "server$index",
                ServerRunConfig(
                    version = "26.3",
                    build = 262,
                    cacheRoot = temp.resolve("cache"),
                    artifactDir = temp.resolve("artefacts").resolve("server$index"),
                    acceptEula = accepted,
                    stopTimeout = stopTimeout,
                ),
            )
        },
    )

    fun start(config: NetworkRunConfig = config()): ServerNetwork = runner.start(config).also { started += it }

    fun stops(): List<String> = Files.readAllLines(stopsLog)

    fun alive(): List<Long> = processes.filter { it.isAlive }.map { it.pid() }

    fun remainingRunDirs(): List<Path> = runDirsCreated.filter { Files.exists(it) }

    override fun close() {
        Thread.interrupted()
        started.forEach { it.stop() }
        processes.forEach { it.destroyForcibly() }
        server.close()
    }

    private companion object {
        const val PROXY_VERSION = "3.4.0"
    }
}
