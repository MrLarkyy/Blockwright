package dev.blockwright.serverrunner

/** One Paper server behind the proxy; [name] is what `/server <name>` switches to. */
data class NetworkBackend(val name: String, val server: ServerRunConfig)
