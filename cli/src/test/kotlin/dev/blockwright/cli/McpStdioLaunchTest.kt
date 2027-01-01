package dev.blockwright.cli

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.Optional
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The installed `blockwright mcp` as a user's MCP client starts it. The only proof that stdout carries JSON-RPC and
 * nothing else (no banner, no logging, no stray print), that it needs no network to start, and that closing stdin ends
 * the process, with no process of ours left behind.
 */
class McpStdioLaunchTest {
    private val install = Path.of(checkNotNull(System.getProperty("blockwright.install")) { "run through :cli:test" })

    private fun command(): List<String> {
        val windows = System.getProperty("os.name").startsWith("Windows")
        return if (windows) listOf("cmd", "/c", install.resolve("bin/blockwright.bat").toString(), "mcp")
        else listOf(install.resolve("bin/blockwright").toString(), "mcp")
    }

    private class Lines(stream: java.io.InputStream) {
        val all = java.util.concurrent.CopyOnWriteArrayList<String>()
        private val queue = LinkedBlockingQueue<Optional<String>>()
        private val reader = Thread {
            stream.bufferedReader().forEachLine {
                all += it
                queue += Optional.of(it)
            }
            queue += Optional.empty()
        }.apply {
            isDaemon = true
            start()
        }

        /** The next line, or null when the stream ended or nothing came in time. */
        fun next(): String? = queue.poll(RESPONSE_SECONDS, TimeUnit.SECONDS)?.orElse(null)

        fun drain() = reader.join(TimeUnit.SECONDS.toMillis(EXIT_SECONDS))
    }

    private fun noResponse(process: Process, out: Lines, err: Lines): String {
        val exit = if (process.waitFor(EXIT_SECONDS, TimeUnit.SECONDS)) "exited with ${process.exitValue()}" else "is still running"
        err.drain()
        return "no response line: the process $exit; stdout: ${out.all}; stderr: ${err.all}"
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun theWindowsScriptStartsFromADeepInstallDirectory(@TempDir temp: Path) {
        val deep = temp.resolve("d".repeat(DEEP_PATH_LENGTH - temp.toString().length - 1))
        check(install.toFile().copyRecursively(deep.toFile())) { "copying the install to $deep failed" }
        val log = temp.resolve("version.log").toFile()
        val builder = ProcessBuilder("cmd", "/c", deep.resolve("bin/blockwright.bat").toString(), "--version")
            .redirectErrorStream(true)
            .redirectOutput(log)
        builder.environment()["JAVA_HOME"] = System.getProperty("java.home")
        val process = builder.start()
        try {
            assertTrue(process.waitFor(RESPONSE_SECONDS, TimeUnit.SECONDS), "--version still running; output: ${log.readText()}")
            assertEquals(0, process.exitValue(), "output: ${log.readText()}")
        } finally {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly().waitFor(EXIT_SECONDS, TimeUnit.SECONDS)
        }
    }

    @Test
    fun stdoutCarriesOnlyJsonRpcAndClosingStdinEndsTheProcessCleanly() {
        val builder = ProcessBuilder(command()).redirectInput(ProcessBuilder.Redirect.PIPE)
        builder.environment()["JAVA_HOME"] = System.getProperty("java.home")
        builder.environment().remove("BLOCKWRIGHT_API_TOKEN")
        builder.environment().remove("BLOCKWRIGHT_MCP_TOKEN")
        val process = builder.start()
        var tree: List<ProcessHandle> = emptyList()
        try {
            val out = Lines(process.inputStream)
            val err = Lines(process.errorStream)
            val stdin = process.outputStream.bufferedWriter()
            fun send(json: String) {
                stdin.write(json)
                stdin.write("\n")
                stdin.flush()
            }

            fun response(): JsonObject = Json.parseToJsonElement(out.next() ?: fail(noResponse(process, out, err))).jsonObject

            send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"launch-test","version":"1"}}}""")
            val initialized = response()
            assertEquals("blockwright", initialized.getValue("result").jsonObject.getValue("serverInfo").jsonObject.getValue("name").jsonPrimitive.content)
            send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
            send("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
            val tools = response().getValue("result").jsonObject.getValue("tools").jsonArray
                .map { it.jsonObject.getValue("name").jsonPrimitive.content }
            assertTrue("create_session" in tools && "list_events" in tools, "tools: $tools")

            tree = process.descendants().toList()
            stdin.close()
            assertTrue(process.waitFor(EXIT_SECONDS, TimeUnit.SECONDS), "still running ${EXIT_SECONDS}s after stdin closed; stderr: ${err.all}")
            assertEquals(0, process.exitValue(), "stderr: ${err.all}")

            Thread.sleep(SETTLE_MILLIS)
            assertEquals(2, out.all.size, "stdout: ${out.all}")
            out.all.forEach { line ->
                val message = Json.parseToJsonElement(line)
                assertTrue(message is JsonObject && message["jsonrpc"] == JsonPrimitive("2.0"), "not JSON-RPC: $line")
            }
            tree.forEach { it.onExit().get(EXIT_SECONDS, TimeUnit.SECONDS) }
        } finally {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
        }
    }

    private companion object {
        const val RESPONSE_SECONDS = 60L
        const val EXIT_SECONDS = 10L
        const val SETTLE_MILLIS = 300L

        // With some sixty jars on a spelled-out class path, this is far past cmd's 8191-character line.
        const val DEEP_PATH_LENGTH = 180
    }
}
