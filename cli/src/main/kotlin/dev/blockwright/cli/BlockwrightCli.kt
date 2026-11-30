package dev.blockwright.cli

import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream

/** The `blockwright` command line. Exit codes: 0 normal, 1 startup failure, 2 usage error. */
class BlockwrightCli(
    private val env: Map<String, String>,
    private val protocolIn: InputStream,
    private val protocolOut: OutputStream,
    private val err: PrintStream,
) {
    fun run(args: List<String>): Int {
        if (args.firstOrNull() != "mcp") {
            err.println(USAGE)
            return EXIT_USAGE
        }
        val options = try {
            McpOptions.parse(args.drop(1), env)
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
        const val USAGE = "usage: blockwright mcp [--http [--port N]] [--api-url URL] [--agent-jar PATH]"
    }
}
