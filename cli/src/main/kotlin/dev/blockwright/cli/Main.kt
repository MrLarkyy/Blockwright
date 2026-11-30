package dev.blockwright.cli

import dev.blockwright.mcp.McpStdio
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    // First, before any library that may print or log to stdout is loaded: stdout is the MCP stream.
    val protocolOut = McpStdio.claimStdout()
    exitProcess(BlockwrightCli(System.getenv(), System.`in`, protocolOut, System.err).run(args.toList()))
}
