package dev.blockwright.serverrunner

/** How every member of a network run ended; [backends] are keyed by name, in their configured order. */
data class NetworkRunResult(val proxy: ServerRunResult, val backends: Map<String, ServerRunResult>)
