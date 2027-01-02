package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiToken
import java.nio.file.Path

/**
 * `blockwright serve [--port N] [--agent-jar PATH]`. The token comes from `BLOCKWRIGHT_API_TOKEN` only (never an
 * argument); without it one is generated. The API always listens on loopback.
 */
data class ServeOptions(
    val port: Int = 0,
    val agentJar: Path? = null,
    val token: ApiToken? = null,
) {
    override fun toString(): String = "ServeOptions(port=$port, agentJar=$agentJar)"

    companion object {
        private const val MAX_PORT = 65535

        fun parse(args: List<String>, env: Map<String, String>): ServeOptions {
            var port = 0
            var agentJar: Path? = null
            val remaining = args.iterator()
            while (remaining.hasNext()) {
                when (val flag = remaining.next()) {
                    "--port" -> port = parsePort(value(flag, remaining))
                    "--agent-jar" -> agentJar = PathArgument.parse(flag, value(flag, remaining))
                    else -> throw UsageException("unknown option '$flag'")
                }
            }
            return ServeOptions(port, agentJar, token(env))
        }

        private fun value(flag: String, remaining: Iterator<String>): String =
            if (remaining.hasNext()) remaining.next() else throw UsageException("$flag needs a value")

        private fun parsePort(text: String): Int =
            text.toIntOrNull()?.takeIf { it in 0..MAX_PORT } ?: throw UsageException("--port must be 0..$MAX_PORT")

        private fun token(env: Map<String, String>): ApiToken? =
            env[McpOptions.API_TOKEN_ENV]?.takeIf { it.isNotBlank() }?.let {
                try {
                    ApiToken.of(it)
                } catch (e: IllegalArgumentException) {
                    throw UsageException("${McpOptions.API_TOKEN_ENV} is not usable: ${e.message}")
                }
            }
    }
}
