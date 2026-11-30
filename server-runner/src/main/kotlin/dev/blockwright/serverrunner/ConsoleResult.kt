package dev.blockwright.serverrunner

/** The server's answer to one console command; [result] is the command's numeric result when it ran. */
data class ConsoleResult(
    val command: String,
    val output: String,
    val status: ConsoleStatus,
    val result: Int?,
    val truncated: Boolean,
)
