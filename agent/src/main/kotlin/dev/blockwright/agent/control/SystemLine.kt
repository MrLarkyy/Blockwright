package dev.blockwright.agent.control

/** A system message as the client received it: [key] is its first translation key, [failure] when its style is red. */
data class SystemLine(val text: String, val key: String? = null, val failure: Boolean = false)
