package dev.blockwright.agent

/**
 * Puts the Microsoft access token into the client's arguments. The launcher keeps the argument at `0` (a command line
 * is readable by other processes) and hands the token over in the environment; this swaps it in memory at the start
 * of `Main.main`. Never logs the token.
 */
object AccessTokenArgs {
    private const val FLAG = "--accessToken"

    fun apply(args: Array<String>, token: String?, identity: AgentIdentity = AgentIdentity.current()): Array<String> {
        if (identity != AgentIdentity.MICROSOFT || token.isNullOrEmpty()) return args
        val at = args.indexOf(FLAG)
        if (at < 0 || at + 1 >= args.size) return args
        return args.copyOf().also { it[at + 1] = token }
    }
}
