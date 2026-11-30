package dev.blockwright.orchestrator.api

import com.sun.net.httpserver.HttpServer
import dev.blockwright.launcher.account.AccountRecord
import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.OnlineAccess
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.launcher.launch.RunDirectory
import dev.blockwright.launcher.launch.Secret
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.PrintStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.pathString
import kotlin.streams.asSequence
import kotlin.time.Duration.Companion.seconds

/**
 * A Microsoft session's access token reaches the client only through its environment and the agent's `Main` hook:
 * the services stub on loopback sees it as `Authorization: Bearer` and nowhere else, and no file, argument, event,
 * API answer or log of the run (client, server, orchestrator) holds it. The account source is a fake; the Paper
 * server stays offline. Runs only in `integrationTest` with `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class MicrosoftTokenCanaryIntegrationTest {
    private val canary = "bw-canary-" + HexFormat.of().formatHex(ByteArray(CANARY_BYTES).also { SecureRandom().nextBytes(it) })

    private class Seen(val method: String, val path: String, val authorization: String?)

    @Test
    fun theTokenReachesTheServicesStubAsABearerAndNowhereElse() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val seen = CopyOnWriteArrayList<Seen>()
        val stub = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { exchange ->
                seen += Seen(exchange.requestMethod, exchange.requestURI.toString(), exchange.requestHeaders.getFirst("Authorization"))
                val body = answer(exchange.requestURI.path, "http://127.0.0.1:${exchange.localAddress.port}").toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }
        val accounts = object : AccountSource {
            private val uuid = UUID.randomUUID()

            override fun list() = listOf(AccountRecord(uuid.toString(), NAME, "client-id"))

            override fun access(ref: String) = OnlineAccess(uuid, Secret(canary), "http://127.0.0.1:${stub.address.port}/minecraft/client")
        }
        val artefacts = RealClients.artefacts.resolve("token-canary")
        artefacts.toFile().deleteRecursively()
        val captured = CapturedStreams()
        try {
            RealClients.startServer("token-canary").use { game ->
                val transport = JdkHttpTransport(DownloadPolicy())
                val endpoint = AgentEndpoint()
                val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, artefacts.resolve("clients"), accounts::access)
                ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close, accounts = accounts).use { server ->
                    val api = IntegrationApi(server)
                    val created = api.create("""{"server":{"host":"127.0.0.1","port":${game.port}},"identity":{"type":"microsoft","account":"$NAME"}}""")
                    val id = created.str("id")!!
                    api.awaitReady(id)

                    val pid = api.pids().getValue(id)
                    val handle = ProcessHandle.of(pid).orElseThrow()
                    val commandLines = mutableSetOf<String>()
                    val deadline = System.nanoTime() + INFO_WAIT.toNanos()
                    var commandLine: String
                    do {
                        val info = handle.info()
                        commandLine = (info.arguments().map { it.joinToString(" ") }.orElse("")) + " " + info.commandLine().orElse("")
                        commandLines += commandLine
                        assertNoCanary("client process arguments", commandLine)
                        if (ARGFILE.containsMatchIn(commandLine)) break
                        Thread.sleep(INFO_POLL_MILLIS)
                    } while (System.nanoTime() < deadline)
                    val argFile = checkNotNull(argFileOf(commandLine, pid)) {
                        "no client argfile found for pid $pid after $INFO_WAIT; process info seen: ${commandLines.map { it.take(ARGS_SHOWN) }}"
                    }
                    assertTrue(argFile.exists(), "argfile $argFile")
                    assertNoCanary("the client argfile", Files.readString(argFile))
                    assertNoCanaryIn(checkNotNull(argFile.parent), "the client run directory")
                    assertNoCanaryIn(game.runDir, "the server run directory")
                    assertNoCanaryIn(game.artifactDir, "the server artefacts")

                    assertEquals("microsoft", created.getValue("identity").jsonObject.str("type"))
                    api.events(id).forEach { assertNoCanary("an event", it.toString()) }
                    assertNoCanary("the session list", api.call("GET", "/v0/events").body())
                    assertEquals(202, api.call("DELETE", "/v0/sessions/$id").statusCode())
                    api.awaitEnded(id, ENDED_WITHIN)
                    api.events(id).forEach { assertNoCanary("an event", it.toString()) }
                    api.answers.forEach { assertNoCanary("an API answer", it) }
                }
                assertNoCanaryIn(game.runDir, "the server run directory")
            }
            assertNoCanaryIn(artefacts, "the artefacts")
            assertEquals(listOf(0L), ClientConsoleLogs.skinLookupsBlocked(artefacts.resolve("clients")), "a Microsoft identity keeps its skin lookups")
        } finally {
            captured.close()
            stub.stop(0)
        }
        assertNoCanary("orchestrator output", captured.text())
        val bearers = seen.filter { it.authorization == "Bearer $canary" }
        println("token canary: ${seen.size} stub requests, ${bearers.size} with the bearer: " + seen.joinToString { "${it.method} ${it.path}" })
        assertTrue(bearers.isNotEmpty(), "the stub never saw the token as a bearer: ${seen.map { "${it.method} ${it.path} ${it.authorization?.take(BEARER_PREFIX)}" }}")
        seen.forEach { request ->
            assertNoCanary("the path of ${request.method} ${request.path}", request.path)
            assertTrue(request.authorization == null || request.authorization == "Bearer $canary", "unexpected authorization on ${request.path}")
        }
    }

    /** The services discovery document the client reads first (all its player endpoints back on this stub), else an empty object. */
    private fun answer(path: String, base: String): String {
        if (path != DISCOVERY_PATH) return if (path == ATTRIBUTES_PATH) """{"privileges":{"onlineChat":{"enabled":true},"multiplayerServer":{"enabled":true},"multiplayerRealms":{"enabled":true},"telemetry":{"enabled":false}}}""" else "{}"
        val endpoints = listOf("getAttributes" to ATTRIBUTES_PATH, "getCertificates" to "/player/certificates", "getBlocklist" to "/privacy/blocklist")
            .joinToString(",") { (name, endpointPath) -> """"$name":{"uri":"$base$endpointPath","validUris":["$base$endpointPath"]}""" }
        val none = """{"endpoints":{}}"""
        return """{"environment":"test","product":"minecraft","discovery":{"product":"minecraft","authentication":$none,"session":$none,"player":{"endpoints":{$endpoints}},"profiles":$none,"telemetry":$none}}"""
    }

    /** The `@argfile` of the command line; Windows does not always show another process's arguments, so the temporary run directory is the fallback. */
    private fun argFileOf(commandLine: String, clientPid: Long): Path? {
        ARGFILE.find(commandLine)?.groupValues?.get(1)?.let { return Path.of(it) }
        val tmp = Path.of(System.getProperty("java.io.tmpdir"))
        return Files.list(tmp).use { entries ->
            entries.asSequence().filter { it.fileName.toString().startsWith(RunDirectory.PREFIX) && ownsClient(it, clientPid) }
                .map { it.resolve("client.args") }.filter { it.exists() }.toList()
        }.singleOrNull()
    }

    private fun ownsClient(dir: Path, clientPid: Long): Boolean = try {
        Files.readAllLines(dir.resolve(RunDirectory.OWNERS_FILE)).any { it.startsWith("client $clientPid ") }
    } catch (_: java.io.IOException) {
        false
    }

    private fun assertNoCanary(where: String, text: String) {
        assertTrue(canary !in text, "the access token leaked into $where")
    }

    private fun assertNoCanaryIn(root: Path, where: String) {
        if (!root.exists()) return
        val needle = canary.toByteArray()
        Files.walk(root).use { paths ->
            paths.asSequence().filter { it.isRegularFile() && Files.size(it) <= MAX_SCANNED_BYTES }.forEach { file ->
                val bytes = try {
                    Files.readAllBytes(file)
                } catch (_: java.io.IOException) {
                    return@forEach
                }
                assertTrue(indexOf(bytes, needle) < 0, "the access token leaked into ${file.pathString} ($where)")
            }
        }
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (start in 0..haystack.size - needle.size) {
            for (offset in needle.indices) if (haystack[start + offset] != needle[offset]) continue@outer
            return start
        }
        return -1
    }

    /** The test JVM's own stdout and stderr, teed while the orchestrator runs. */
    private class CapturedStreams {
        private val buffer = ByteArrayOutputStream()
        private val out = System.out
        private val err = System.err

        init {
            System.setOut(PrintStream(Tee(out, buffer), true))
            System.setErr(PrintStream(Tee(err, buffer), true))
        }

        fun text(): String = synchronized(buffer) { buffer.toString(Charsets.UTF_8) }

        fun close() {
            System.setOut(out)
            System.setErr(err)
        }

        private class Tee(private val first: OutputStream, private val second: OutputStream) : OutputStream() {
            override fun write(b: Int) {
                first.write(b)
                synchronized(second) { second.write(b) }
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                first.write(b, off, len)
                synchronized(second) { second.write(b, off, len) }
            }
        }
    }

    private companion object {
        val INFO_WAIT: java.time.Duration = java.time.Duration.ofSeconds(10)
        const val INFO_POLL_MILLIS = 200L
        const val ARGS_SHOWN = 300
        val ARGFILE = Regex("""@(\S+client\.args)""")
        const val NAME = "bw_canary"
        const val DISCOVERY_PATH = "/minecraft/client"
        const val ATTRIBUTES_PATH = "/player/attributes"
        const val CANARY_BYTES = 16
        const val MAX_SCANNED_BYTES = 256L * 1024 * 1024
        const val BEARER_PREFIX = 20
        val ENDED_WITHIN = 60.seconds
    }
}
