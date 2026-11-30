package dev.blockwright.serverrunner

/**
 * Runs console commands over RCON and reads the exit status back through vanilla: the command runs under
 * `execute store`, which records success (1/0) and the numeric result in the `blockwright:console` command
 * storage; a command that does not parse leaves the reset marker (-1) in place. The storage is a side effect on
 * the throwaway world.
 */
internal class ServerConsole(private val rcon: RconClient) {
    fun run(command: String): ConsoleResult {
        requireValid(command)
        rcon.execute(RESET)
        val response = rcon.execute(WRAP + command)
        val read = rcon.execute(READ).output
        val success = SUCCESS.find(read)?.groupValues?.get(1)?.toIntOrNull()
        val result = RESULT.find(read)?.groupValues?.get(1)?.toIntOrNull()
        if (success == null || result == null) throw ServerRunnerException("the server console status could not be read")
        val status = when (success) {
            1 -> ConsoleStatus.OK
            0 -> ConsoleStatus.FAILED
            else -> ConsoleStatus.INVALID
        }
        return ConsoleResult(command, response.output, status, result.takeIf { status != ConsoleStatus.INVALID }, response.truncated)
    }

    private fun requireValid(command: String) {
        require(command.isNotBlank()) { "a console command is not empty" }
        require(command.length <= MAX_COMMAND) { "a console command has at most $MAX_COMMAND characters" }
        require(command.none { it.isISOControl() }) { "a console command is a single line without control characters" }
    }

    private companion object {
        const val MAX_COMMAND = 1000
        const val STORAGE = "blockwright:console"
        const val RESET = "data merge storage $STORAGE {s:-1b,r:0}"
        const val WRAP = "execute store success storage $STORAGE s byte 1 store result storage $STORAGE r int 1 run "
        const val READ = "data get storage $STORAGE"
        val SUCCESS = Regex("""\bs:\s*(-?\d+)b""")
        val RESULT = Regex("""\br:\s*(-?\d+)""")
    }
}
