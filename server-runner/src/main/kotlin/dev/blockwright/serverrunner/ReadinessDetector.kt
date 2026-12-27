package dev.blockwright.serverrunner

/** Recognises the "ready" console line of Paper and of Velocity, which has no help suffix. */
object ReadinessDetector {
    private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    private val READY = Regex("""Done \([0-9.,]+s\)! For help, type "help"""")
    private val VELOCITY_READY = Regex("""Done \([0-9.,]+s\)!""")

    fun isReady(line: String): Boolean = matches(READY, line)

    fun isVelocityReady(line: String): Boolean = matches(VELOCITY_READY, line)

    private fun matches(pattern: Regex, line: String): Boolean = pattern.containsMatchIn(ANSI.replace(line, ""))
}
