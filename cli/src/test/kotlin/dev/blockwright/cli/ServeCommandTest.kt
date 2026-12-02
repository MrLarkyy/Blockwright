package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.api.ApiToken
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** `serve` in-process over fake clients: what it prints, who it lets in, how it stops and how it fails. */
class ServeCommandTest {
    private val stderr = ByteArrayOutputStream()
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    private fun fakeApi(options: ServeOptions): ApiServer {
        val endpoint = AgentEndpoint()
        val config = ApiConfig(port = options.port, token = options.token ?: ApiToken.generate())
        return ApiServer(config, FakeClientSpawner(endpoint), endpoint)
    }

    private fun command(options: ServeOptions, stop: StopSignal, start: (ServeOptions) -> ApiServer = ::fakeApi) =
        ServeCommand(options, PrintStream(stderr, true), stop, start)

    /** Runs `serve` on its own thread until [body] is done, then stops it and returns its exit code. */
    private fun <T> serving(options: ServeOptions = ServeOptions(), body: (url: String) -> T): Pair<T, Int> {
        val stop = StopSignal { _, _ -> null }
        val exit = CompletableFuture.supplyAsync { command(options, stop).run() }
        try {
            val url = awaitStderr(Regex("""API at (\S+)"""))
            val result = body(url)
            stop.stop()
            return result to exit.get(20, TimeUnit.SECONDS)
        } finally {
            stop.stop()
        }
    }

    private fun awaitStderr(pattern: Regex): String {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (true) {
            pattern.find(stderr.toString())?.let { return it.groupValues[1] }
            check(System.nanoTime() < deadline) { "no stderr line matching $pattern; stderr: $stderr" }
            Thread.sleep(25)
        }
    }

    private fun get(url: String, bearer: String?): Int {
        val request = HttpRequest.newBuilder(URI("$url/v0/sessions")).timeout(Duration.ofSeconds(10))
            .also { builder -> bearer?.let { builder.header("Authorization", "Bearer $it") } }
            .GET().build()
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    private fun refuses(url: String): Boolean = try {
        val uri = URI(url)
        Socket().use { it.connect(InetSocketAddress(uri.host, uri.port), 2000) }
        false
    } catch (_: IOException) {
        true
    }

    @Test
    fun aGeneratedTokenIsPrintedOnceAndTheApiWantsIt() {
        val (seen, exit) = serving { url ->
            val token = awaitStderr(Regex("""API token for this run: (\S+)"""))
            assertEquals(401, get(url, bearer = null))
            assertEquals(200, get(url, bearer = token))
            url to token
        }

        val (url, token) = seen
        assertEquals(BlockwrightCli.EXIT_OK, exit, stderr.toString())
        assertEquals(1, Regex(Regex.escape(token)).findAll(stderr.toString()).count(), stderr.toString())
        assertTrue(url.startsWith("http://127.0.0.1:"), url)
    }

    @Test
    fun aSuppliedTokenIsNeverPrinted() {
        val supplied = "supplied-api-token-0123456789abcdef0123456789"

        val (_, exit) = serving(ServeOptions(token = ApiToken.of(supplied))) { url ->
            assertEquals(401, get(url, bearer = null))
            assertEquals(200, get(url, bearer = supplied))
        }

        assertEquals(BlockwrightCli.EXIT_OK, exit)
        assertFalse(supplied in stderr.toString(), stderr.toString())
        assertFalse("API token" in stderr.toString(), stderr.toString())
    }

    @Test
    fun stoppingReturnsZeroAndClosesThePort() {
        val (url, exit) = serving { it }

        assertEquals(BlockwrightCli.EXIT_OK, exit, stderr.toString())
        assertTrue(refuses(url), "the API port is still open after the command returned")
    }

    @Test
    fun aStopBeforeTheApiIsUpStillExitsZero() {
        val stop = StopSignal { _, _ -> null }
        stop.stop()

        assertEquals(BlockwrightCli.EXIT_OK, command(ServeOptions(), stop).run(), stderr.toString())
    }

    @Test
    fun aPortInUseIsAStartupFailureWithOneLineAndNoToken() {
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { held ->
            val exit = command(ServeOptions(port = held.localPort), StopSignal { _, _ -> null }).run()

            val lines = stderr.toString().lines().filter { it.isNotBlank() }
            assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, exit)
            assertEquals(1, lines.size, stderr.toString())
            assertFalse("token" in stderr.toString())
        }
    }

    @Test
    fun aMissingAgentJarIsAStartupFailureWithOneLine(@TempDir dir: Path) {
        val options = ServeOptions(agentJar = dir.resolve("absent.jar"))
        val exit = ServeCommand(options, PrintStream(stderr, true), StopSignal { _, _ -> null }).run()

        assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, exit)
        assertEquals(1, stderr.toString().lines().count { it.isNotBlank() }, stderr.toString())
        assertTrue("absent.jar" in stderr.toString())
    }
}
