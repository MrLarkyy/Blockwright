package dev.blockwright.cli

import dev.blockwright.orchestrator.scenario.ScenarioTarget
import java.nio.file.Path

/** `blockwright run <file> [--server host:port] [--report-dir DIR] [--agent-jar PATH]`. */
data class RunOptions(
    val file: Path,
    val server: ScenarioTarget? = null,
    val reportDir: Path? = null,
    val agentJar: Path? = null,
) {
    companion object {
        private const val MAX_PORT = 65535
        private val HOST = Regex("^[A-Za-z0-9._-]{1,253}$")

        fun parse(args: List<String>): RunOptions {
            var file: Path? = null
            var server: ScenarioTarget? = null
            var reportDir: Path? = null
            var agentJar: Path? = null
            val remaining = args.iterator()
            while (remaining.hasNext()) {
                val arg = remaining.next()
                when {
                    arg == "--server" -> server = parseServer(value(arg, remaining))
                    arg == "--report-dir" -> reportDir = Path.of(value(arg, remaining))
                    arg == "--agent-jar" -> agentJar = Path.of(value(arg, remaining))
                    arg.startsWith("--") -> throw UsageException("unknown option '$arg'")
                    file != null -> throw UsageException("one scenario file only, found a second: '$arg'")
                    else -> file = Path.of(arg)
                }
            }
            return RunOptions(file ?: throw UsageException("run needs a scenario file"), server, reportDir, agentJar)
        }

        private fun value(flag: String, remaining: Iterator<String>): String =
            if (remaining.hasNext()) remaining.next() else throw UsageException("$flag needs a value")

        private fun parseServer(text: String): ScenarioTarget {
            val host = text.substringBeforeLast(':', "")
            val port = text.substringAfterLast(':', "").toIntOrNull()
            if (!HOST.matches(host) || port == null || port !in 1..MAX_PORT) {
                throw UsageException("--server must be host:port with a port of 1..$MAX_PORT")
            }
            return ScenarioTarget(host, port)
        }
    }
}
