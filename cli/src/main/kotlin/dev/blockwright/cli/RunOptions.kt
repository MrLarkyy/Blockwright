package dev.blockwright.cli

import dev.blockwright.orchestrator.scenario.BatchOptions
import dev.blockwright.orchestrator.scenario.ScenarioTarget
import dev.blockwright.serverrunner.PaperBuild
import java.nio.file.Path

/** The arguments of `blockwright run`; docs/cli.md lists them. [maxMemoryMiB] is null when the machine decides. */
data class RunOptions(
    val files: List<Path>,
    val server: ScenarioTarget? = null,
    val reportDir: Path? = null,
    val agentJar: Path? = null,
    val repeat: Int = 1,
    val untilFailure: Boolean = false,
    val parallel: Int = 1,
    val maxClients: Int = BatchOptions.DEFAULT_MAX_CLIENTS,
    val maxMemoryMiB: Long? = null,
    val keepPassed: Boolean = false,
    val paper: String? = null,
    val plugins: List<Path> = emptyList(),
    val acceptEula: Boolean = false,
) {
    companion object {
        private const val MAX_PORT = 65535
        private val HOST = Regex("^[A-Za-z0-9._-]{1,253}$")

        fun parse(args: List<String>): RunOptions {
            val files = ArrayList<Path>()
            var server: ScenarioTarget? = null
            var reportDir: Path? = null
            var agentJar: Path? = null
            var repeat: Int? = null
            var untilFailure = false
            var parallel = 1
            var maxClients = BatchOptions.DEFAULT_MAX_CLIENTS
            var maxMemoryMiB: Long? = null
            var keepPassed = false
            var paper: String? = null
            val plugins = ArrayList<Path>()
            var acceptEula = false
            val remaining = args.iterator()
            while (remaining.hasNext()) {
                val arg = remaining.next()
                when {
                    arg == "--server" -> server = parseServer(value(arg, remaining))
                    arg == "--report-dir" -> reportDir = PathArgument.parse(arg, value(arg, remaining))
                    arg == "--agent-jar" -> agentJar = PathArgument.parse(arg, value(arg, remaining))
                    arg == "--repeat" -> repeat = number(arg, remaining, BatchOptions.MAX_REPEAT.toLong()).toInt()
                    arg == "--until-failure" -> untilFailure = true
                    arg == "--parallel" -> parallel = number(arg, remaining, BatchOptions.MAX_PARALLEL.toLong()).toInt()
                    arg == "--max-clients" -> maxClients = number(arg, remaining, BatchOptions.MAX_CLIENTS.toLong()).toInt()
                    arg == "--max-memory" -> maxMemoryMiB = number(arg, remaining, Long.MAX_VALUE)
                    arg == "--keep-passed" -> keepPassed = true
                    arg == "--paper" -> paper = value(arg, remaining)
                    arg == "--plugin" -> plugins.add(PathArgument.parse(arg, value(arg, remaining)))
                    arg == "--accept-eula" -> acceptEula = true
                    arg.startsWith("--") -> throw UsageException("unknown option '$arg'")
                    else -> files.add(PathArgument.parse("the scenario file", arg))
                }
            }
            if (files.isEmpty()) throw UsageException("run needs a scenario file")
            if (untilFailure && repeat == null) throw UsageException("--until-failure needs --repeat")
            if (keepPassed && reportDir == null) throw UsageException("--keep-passed needs --report-dir")
            if (paper == null && plugins.isNotEmpty()) throw UsageException("--plugin needs --paper")
            if (paper == null && acceptEula) throw UsageException("--accept-eula needs --paper")
            paper?.let { requirePaper(it, server, acceptEula) }
            return RunOptions(
                files, server, reportDir, agentJar, repeat ?: 1, untilFailure, parallel, maxClients, maxMemoryMiB, keepPassed,
                paper, plugins, acceptEula,
            )
        }

        private fun requirePaper(version: String, server: ScenarioTarget?, acceptEula: Boolean) {
            if (server != null) throw UsageException("--paper cannot be used with --server")
            try {
                PaperBuild.requireVersion(version)
            } catch (e: IllegalArgumentException) {
                throw UsageException("--paper: ${e.message.orEmpty().filterNot(Char::isISOControl)}")
            }
            if (!acceptEula) {
                throw UsageException("--paper needs --accept-eula: with it you accept the Minecraft EULA, https://aka.ms/MinecraftEULA")
            }
        }

        private fun value(flag: String, remaining: Iterator<String>): String =
            if (remaining.hasNext()) remaining.next() else throw UsageException("$flag needs a value")

        private fun number(flag: String, remaining: Iterator<String>, max: Long): Long =
            value(flag, remaining).toLongOrNull()?.takeIf { it in 1..max }
                ?: throw UsageException("$flag must be a whole number of 1..$max")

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
