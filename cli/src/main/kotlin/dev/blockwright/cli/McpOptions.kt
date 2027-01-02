package dev.blockwright.cli

import dev.blockwright.mcp.McpToken
import dev.blockwright.protocol.LoopbackHosts
import java.net.URI
import java.nio.file.Path

/**
 * `blockwright mcp [--http [--port N]] [--api-url URL] [--agent-jar PATH]`. Secrets come from the environment only:
 * `BLOCKWRIGHT_API_TOKEN` (required with `--api-url`) and `BLOCKWRIGHT_MCP_TOKEN` (optional, `--http`).
 */
data class McpOptions(
    val http: Boolean = false,
    val port: Int = 0,
    val apiUrl: URI? = null,
    val apiToken: String? = null,
    val agentJar: Path? = null,
    val mcpToken: McpToken? = null,
) {
    override fun toString(): String = "McpOptions(http=$http, port=$port, apiUrl=$apiUrl, agentJar=$agentJar)"

    companion object {
        const val API_TOKEN_ENV = "BLOCKWRIGHT_API_TOKEN"
        const val MCP_TOKEN_ENV = "BLOCKWRIGHT_MCP_TOKEN"
        private const val MAX_PORT = 65535

        fun parse(args: List<String>, env: Map<String, String>): McpOptions {
            var http = false
            var port: Int? = null
            var apiUrl: URI? = null
            var agentJar: Path? = null
            val remaining = args.iterator()
            while (remaining.hasNext()) {
                when (val flag = remaining.next()) {
                    "--http" -> http = true
                    "--port" -> port = parsePort(value(flag, remaining))
                    "--api-url" -> apiUrl = parseApiUrl(value(flag, remaining))
                    "--agent-jar" -> agentJar = PathArgument.parse(flag, value(flag, remaining))
                    else -> throw UsageException("unknown option '$flag'")
                }
            }
            if (port != null && !http) throw UsageException("--port needs --http")
            val apiToken = env[API_TOKEN_ENV]?.takeIf { it.isNotBlank() }
            if (apiUrl != null && apiToken == null) throw UsageException("--api-url needs the API token in $API_TOKEN_ENV")
            return McpOptions(http, port ?: 0, apiUrl, apiToken, agentJar, mcpToken(env))
        }

        private fun value(flag: String, remaining: Iterator<String>): String =
            if (remaining.hasNext()) remaining.next() else throw UsageException("$flag needs a value")

        private fun parsePort(text: String): Int =
            text.toIntOrNull()?.takeIf { it in 0..MAX_PORT } ?: throw UsageException("--port must be 0..$MAX_PORT")

        private fun parseApiUrl(text: String): URI {
            val uri = runCatching { URI(text) }.getOrNull()
            val host = uri?.host
            if (uri == null || host == null || uri.scheme !in setOf("http", "https")) {
                throw UsageException("--api-url must be an http(s) URL with a host")
            }
            if (uri.scheme == "http" && !LoopbackHosts.isLoopback(host)) {
                throw UsageException("--api-url sends the token in clear text: use https or a loopback host")
            }
            return uri
        }

        private fun mcpToken(env: Map<String, String>): McpToken? = env[MCP_TOKEN_ENV]?.takeIf { it.isNotBlank() }?.let {
            try {
                McpToken.of(it)
            } catch (e: IllegalArgumentException) {
                throw UsageException("$MCP_TOKEN_ENV is not usable: ${e.message}")
            }
        }
    }
}
