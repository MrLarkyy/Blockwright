package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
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
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** The command in-process: startup failures, the `--api-url` flow over a real API on fake clients, and the stdio stream. */
class McpCommandTest {
    private val secret = "api-token-0123456789abcdef0123456789"
    private val stdout = ByteArrayOutputStream()
    private val stderr = ByteArrayOutputStream()

    private fun run(options: McpOptions, stdin: InputStream = InputStream.nullInputStream()): Int =
        McpCommand(options, stdin, stdout, PrintStream(stderr, true)).run()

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
            try { exit.get(12, TimeUnit.SECONDS) } catch (e: Exception) { dump(); throw e }

            assertEquals(BlockwrightCli.EXIT_OK, exit.get(30, TimeUnit.SECONDS), stderr.toString())
            val output = lines(stdout)
            assertEquals(2, output.size, stdout.toString())
            assertTrue("create_session" in output[1], output[1].take(300))
        }
    }

    private fun dump() {
        val sb = StringBuilder()
        for ((t, st) in Thread.getAllStackTraces()) {
            sb.appendLine(t.name)
            st.forEach { sb.appendLine("  $it") }
        }
        sb.appendLine("STDERR " + stderr.toString())
        java.io.File("C:/Users/tadea/Documents/Claude/blockwright/.journal/tmp/BW-19-dump5.txt").writeText(sb.toString())
    }

    private fun awaitLines(count: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (lines(stdout).size < count) {
            check(System.nanoTime() < deadline) { "no $count lines on stdout; stderr: $stderr" }
            Thread.sleep(25)
        }
    }
}
