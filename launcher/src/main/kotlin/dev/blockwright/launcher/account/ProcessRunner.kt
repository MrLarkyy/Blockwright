package dev.blockwright.launcher.account

/** Runs a secret-store command line tool; [stdin] is how a secret reaches it, so no secret is ever in an argument. */
fun interface ProcessRunner {
    class Result(val exitCode: Int, val stdout: String)

    /** Throws [java.io.IOException] when the tool cannot start. */
    fun run(command: List<String>, stdin: String?): Result
}
