package dev.blockwright.cli

import dev.blockwright.launcher.account.Accounts
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream

/**
 * The `blockwright` command line; docs/cli.md is the authority on every command's exit codes. `run`: 0 passed,
 * 1 failed, 2 invalid or usage, 3 error, 4 unstable. `serve`: 0 stopped, 1 startup failure, 2 usage. `mcp`: 0 stdin ended or
 * stopped (`--http`), 1 startup failure, 2 usage. `account`: 0, 1, 2. `help`, `--version`: 0. No command or an unknown
 * one: 2.
 */
class BlockwrightCli(
    private val env: Map<String, String>,
    private val protocolIn: InputStream,
    private val protocolOut: OutputStream,
    private val err: PrintStream,
    private val accounts: () -> Accounts = { Accounts.forUser() },
) {
    fun run(args: List<String>): Int {
        return when (args.firstOrNull()) {
            "mcp" -> mcp(args.drop(1))
            "run" -> runScenario(args.drop(1))
            "serve" -> serve(args.drop(1))
            "account" -> AccountCommand(accounts, env, PrintStream(protocolOut, true), err).run(args.drop(1))
            "help", "--help", "-h" -> print(USAGE)
            "--version", "version" -> print(versionLine())
            else -> {
                err.println(USAGE)
                EXIT_USAGE
            }
        }
    }

    private fun print(text: String): Int {
        PrintStream(protocolOut, true).println(text)
        return EXIT_OK
    }

    private fun versionLine() =
        "blockwright ${BuildInfo.version} (client ${BuildInfo.minecraftVersion}, Java ${System.getProperty("java.version")} at ${System.getProperty("java.home")})"

    private fun runScenario(args: List<String>): Int {
        val options = try {
            RunOptions.parse(args)
        } catch (e: UsageException) {
            return usage(e)
        }
        return RunCommand(options, PrintStream(protocolOut, true), err).run()
    }

    private fun mcp(args: List<String>): Int {
        val options = try {
            McpOptions.parse(args, env)
        } catch (e: UsageException) {
            return usage(e)
        }
        return McpCommand(options, protocolIn, protocolOut, err).run()
    }

    private fun serve(args: List<String>): Int {
        val options = try {
            ServeOptions.parse(args, env)
        } catch (e: UsageException) {
            return usage(e)
        }
        return StopSignal().use { ServeCommand(options, err, it).run() }
    }

    private fun usage(e: UsageException): Int {
        err.println("blockwright: ${e.message}")
        err.println(USAGE)
        return EXIT_USAGE
    }

    companion object {
        const val EXIT_OK = 0
        const val EXIT_STARTUP_FAILURE = 1
        const val EXIT_USAGE = 2
        const val USAGE = "usage: blockwright run FILE... [--server HOST:PORT] [--report-dir DIR] [--agent-jar PATH]\n" +
            "                       [--repeat N] [--until-failure] [--parallel N] [--max-clients N] [--max-memory MIB]\n" +
            "                       [--keep-passed] [--paper VERSION [--plugin JAR]... --accept-eula]\n" +
            "       blockwright serve [--port N] [--agent-jar PATH]\n" +
            "       blockwright mcp [--http [--port N]] [--api-url URL] [--agent-jar PATH]\n" +
            "       blockwright account login [--client-id ID] | list | remove NAME_OR_UUID\n" +
            "       blockwright help | --version\n" +
            "exit codes: docs/cli.md"
    }
}
