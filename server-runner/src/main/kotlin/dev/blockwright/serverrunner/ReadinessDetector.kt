package dev.blockwright.serverrunner

/** Recognises the "ready" console line of Paper and of Velocity, which has no help suffix. */
object ReadinessDetector {
    private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    private val READY = Regex("""Done \([0-9.,]+s\)! For help, type "help"""")
    private val VELOCITY_READY = Regex("""Done \([0-9.,]+s\)!""")

    // Velocity's own log lines carry no logger name, so a plugin's message does not match.
    private val VELOCITY_BIND_FAILURE = Regex("""ERROR]: Can't bind to """)

    /** Velocity stays alive when it cannot bind its port, so this line is the only early sign of it. */
    fun isVelocityBindFailure(line: String): Boolean = matches(VELOCITY_BIND_FAILURE, line)

    fun isReady(line: String): Boolean = matches(READY, line)

    fun isVelocityReady(line: String): Boolean = matches(VELOCITY_READY, line)

    private fun matches(pattern: Regex, line: String): Boolean = pattern.containsMatchIn(ANSI.replace(line, ""))
}
