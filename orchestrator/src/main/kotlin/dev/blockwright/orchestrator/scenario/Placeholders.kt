package dev.blockwright.orchestrator.scenario

/** The `${...}` names a scenario's string arguments may use; any other `${` is an error. */
object Placeholders {
    const val HOST = "server.host"
    const val PORT = "server.port"
    const val PLAYER = "player"

    val names = setOf(HOST, PORT, PLAYER)

    private const val NAMED_PLAYER = "$PLAYER."

    private val token = Regex("""\$\{([^}]*)(\}?)""")

    /**
     * What is wrong with the placeholders in [text]: an unknown name or an unterminated `${`; empty when all are fine.
     * [clients] are the declared client names, each of which makes `${player.NAME}` known.
     */
    fun problems(text: String, clients: Set<String> = emptySet()): List<String> {
        val known = names + clients.map { NAMED_PLAYER + it }
        return token.findAll(text).mapNotNull { match ->
            val name = match.groupValues[1]
            when {
                match.groupValues[2].isEmpty() -> "unterminated placeholder"
                name.startsWith(ScenarioParameters.PREFIX) ->
                    "\${$name} is not replaced: only the file's own text may use `${ScenarioParameters.KEY}`, a value is not expanded again"
                name !in known -> "unknown placeholder \${$name}, expected one of ${known.joinToString { "\${$it}" }}"
                else -> null
            }
        }.toList()
    }

    /** [text] with every known placeholder replaced; call it on text that has no [problems]. [players] is by client name. */
    fun substitute(text: String, host: String, port: Int, player: String, players: Map<String, String> = emptyMap()): String =
        token.replace(text) { match ->
            when (val name = match.groupValues[1]) {
                HOST -> host
                PORT -> port.toString()
                PLAYER -> player
                else -> name.takeIf { it.startsWith(NAMED_PLAYER) }?.let { players[it.removePrefix(NAMED_PLAYER)] } ?: match.value
            }
        }
}
