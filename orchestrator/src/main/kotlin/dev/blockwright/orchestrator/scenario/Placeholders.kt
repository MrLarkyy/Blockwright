package dev.blockwright.orchestrator.scenario

/** The `${...}` names a scenario's string arguments may use; any other `${` is an error. */
object Placeholders {
    const val HOST = "server.host"
    const val PORT = "server.port"
    const val PLAYER = "player"

    val names = setOf(HOST, PORT, PLAYER)

    private val token = Regex("""\$\{([^}]*)(\}?)""")

    /** What is wrong with the placeholders in [text]: an unknown name or an unterminated `${`; empty when all are fine. */
    fun problems(text: String): List<String> = token.findAll(text).mapNotNull { match ->
        val name = match.groupValues[1]
        when {
            match.groupValues[2].isEmpty() -> "unterminated placeholder"
            name !in names -> "unknown placeholder \${$name}, expected one of ${names.joinToString { "\${$it}" }}"
            else -> null
        }
    }.toList()

    /** [text] with every known placeholder replaced; call it on text that has no [problems]. */
    fun substitute(text: String, host: String, port: Int, player: String): String = token.replace(text) { match ->
        when (match.groupValues[1]) {
            HOST -> host
            PORT -> port.toString()
            PLAYER -> player
            else -> match.value
        }
    }
}
