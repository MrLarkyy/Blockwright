package dev.blockwright.cli

import dev.blockwright.launcher.account.Accounts
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream

/** The `blockwright` command line. Exit codes: 0 normal, 1 startup failure, 2 usage error (`run`: 0 passed, 1 failed, 2 invalid, 3 error). */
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
            "account" -> AccountCommand(accounts, env, PrintStream(protocolOut, true), err).run(args.drop(1))
            else -> {
                err.println(USAGE)
                EXIT_USAGE
            }
        }
    }

    private fun runScenario(args: List<String>): Int {
        val options = try {
            RunOptions.parse(args)
        } catch (e: UsageException) {
            err.println("blockwright: ${e.message}")
            err.println(USAGE)
            return EXIT_USAGE
        }
        return RunCommand(options, PrintStream(protocolOut, true), err).run()
    }

    private fun mcp(args: List<String>): Int {
        val options = try {
            McpOptions.parse(args, env)
        } catch (e: UsageException) {
            err.println("blockwright: ${e.message}")
            err.println(USAGE)
            return EXIT_USAGE
        }
        return McpCommand(options, protocolIn, protocolOut, err).run()
    }

    companion object {
        const val EXIT_OK = 0
        const val EXIT_STARTUP_FAILURE = 1
        const val EXIT_USAGE = 2
        const val USAGE = "usage: blockwright mcp [--http [--port N]] [--api-url URL] [--agent-jar PATH]\n" +
            "       blockwright run FILE [--server HOST:PORT] [--report-dir DIR] [--agent-jar PATH]\n" +
            "       blockwright account login [--client-id ID] | list | remove NAME_OR_UUID"
    }
}
