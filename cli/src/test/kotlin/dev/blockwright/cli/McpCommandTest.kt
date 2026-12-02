package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.mcp.McpToken
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.io.PrintStream
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** The command in-process: startup failures, the `--api-url` flow over a real API on fake clients, and the stdio stream. */
class McpCommandTest {
    private val secret = "api-token-0123456789abcdef0123456789"
    private val stdout = ByteArrayOutputStream()
    private val stderr = ByteArrayOutputStream()

    private fun run(
        options: McpOptions,
        stdin: InputStream = InputStream.nullInputStream(),
        stop: () -> StopSignal = { StopSignal { _, _ -> null } },
    ): Int = McpCommand(options, stdin, stdout, PrintStream(stderr, true), stop).run()

    private fun lines(stream: ByteArrayOutputStream) = stream.toString().lines().filter { it.isNotBlank() }

    @Test
    fun aMissingAgentJarIsAStartupFailureWithOneLine(@TempDir dir: Path) {
        val exit = run(McpOptions(agentJar = dir.resolve("absent.jar")))

        assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, exit)
        assertEquals(1, lines(stderr).size, stderr.toString())
        assertTrue("absent.jar" in stderr.toString())
        assertEquals(0, stdout.size())
    }

    @Test
    fun anUnreachableApiIsAStartupFailureThatNeverPrintsTheToken() {
        val port = ServerSocket(0).use { it.localPort }

        val exit = run(McpOptions(apiUrl = URI("http://127.0.0.1:$port"), apiToken = secret))

        assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, exit)
        assertEquals(1, lines(stderr).size, stderr.toString())
        assertFalse(secret in stderr.toString() || secret in stdout.toString())
    }

    @Test
    fun aRefusedTokenIsAStartupFailure() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { api ->
            val exit = run(McpOptions(apiUrl = URI("http://127.0.0.1:${api.port}"), apiToken = secret))

            assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, exit)
            assertFalse(secret in stderr.toString())
        }
    }

    @Test
    fun anApiUrlServesTheToolsOverStdioAndStdinEndingExitsZero() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { api ->
            val stdinWriter = PipedOutputStream()
            val stdin = PipedInputStream(stdinWriter)
            val options = McpOptions(apiUrl = URI("http://127.0.0.1:${api.port}"), apiToken = api.token.reveal())
            val exit = CompletableFuture.supplyAsync { run(options, stdin) }

            fun send(json: String) {
                stdinWriter.write((json + "\n").toByteArray())
                stdinWriter.flush()
            }
            send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}""")
            send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
            send("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
            awaitLines(2)
            stdinWriter.close()

            assertEquals(BlockwrightCli.EXIT_OK, exit.get(30, TimeUnit.SECONDS), stderr.toString())
            val output = lines(stdout)
            assertEquals(2, output.size, stdout.toString())
            assertTrue("create_session" in output[1] && "list_events" in output[1], output[1].take(300))
            assertFalse(api.token.reveal() in stderr.toString() + stdout.toString())
        }
    }

    @Test
    fun theLastRequestIsAnsweredWhenStdinEndsRightAfterIt() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { api ->
            val batch = listOf(
                """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}""",
                """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
                """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""",
            ).joinToString("\n", postfix = "\n")
            val options = McpOptions(apiUrl = URI("http://127.0.0.1:${api.port}"), apiToken = api.token.reveal())

            val exit = CompletableFuture.supplyAsync { run(options, batch.byteInputStream()) }

            assertEquals(BlockwrightCli.EXIT_OK, exit.get(30, TimeUnit.SECONDS), stderr.toString())
            val output = lines(stdout)
            assertEquals(2, output.size, stdout.toString())
            assertTrue("create_session" in output[1], output[1].take(300))
        }
    }

    @Test
    fun httpPrintsAGeneratedTokenToStderrOnlyAndServesItUntilInterrupted() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { api ->
            val options = McpOptions(http = true, port = 0, apiUrl = URI("http://127.0.0.1:${api.port}"), apiToken = api.token.reveal())

            val url = withHttpCommand(options) { url ->
                val token = awaitStderr(Regex("""bearer token for this run: (\S+)"""))
                assertEquals(0, stdout.size())
                assertEquals(401, post(url, bearer = null).statusCode())
                val accepted = post(url, bearer = token)
                assertEquals(200, accepted.statusCode(), accepted.body())
                url
            }

            assertFalse(api.token.reveal() in stderr.toString() + stdout.toString())
            assertTrue(refuses(URI(url)), "the HTTP port is still open after the command returned")
        }
    }

    @Test
    fun httpWithASuppliedTokenNeverPrintsIt() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { api ->
            val supplied = "supplied-mcp-token-0123456789abcdef0123456789"
            val options = McpOptions(
                http = true, port = 0, apiUrl = URI("http://127.0.0.1:${api.port}"), apiToken = api.token.reveal(),
                mcpToken = McpToken.of(supplied),
            )

            withHttpCommand(options) { url ->
                assertEquals(401, post(url, bearer = null).statusCode())
                val accepted = post(url, bearer = supplied)
                assertEquals(200, accepted.statusCode(), accepted.body())
            }

            assertFalse("bearer token" in stderr.toString(), stderr.toString())
            val output = stderr.toString() + stdout.toString()
            assertFalse(supplied in output || api.token.reveal() in output)
        }
    }

    /** Runs the blocking `--http` command on its own thread, hands over the printed URL, always stops and joins it; it must exit 0. */
    private fun <T> withHttpCommand(options: McpOptions, body: (String) -> T): T {
        val exit = CompletableFuture<Int>()
        val stop = StopSignal { _, _ -> null }
        val thread = Thread({ exit.complete(run(options, stop = { stop })) }, "mcp-http-command")
        thread.isDaemon = true
        thread.start()
        try {
            val url = awaitStderr(Regex("""MCP server at (\S+)"""))
            return body(url)
        } finally {
            stop.stop()
            thread.join(TimeUnit.SECONDS.toMillis(20))
            assertFalse(thread.isAlive, "the command did not return after the stop")
            assertEquals(BlockwrightCli.EXIT_OK, exit.getNow(-1), stderr.toString())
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

    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    private fun post(url: String, bearer: String?): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .also { builder -> bearer?.let { builder.header("Authorization", "Bearer $it") } }
            .POST(HttpRequest.BodyPublishers.ofString("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}"""))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun refuses(uri: URI): Boolean = try {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(uri.host, uri.port), 2000) }
        false
    } catch (_: java.io.IOException) {
        true
    }

    private fun awaitLines(count: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (lines(stdout).size < count) {
            check(System.nanoTime() < deadline) { "no $count lines on stdout; stderr: $stderr" }
            Thread.sleep(25)
        }
    }
}
