package dev.blockwright.serverrunner

/** A Velocity proxy with its backends. Players are sent to the backends in list order. */
data class NetworkRunConfig(val proxy: ProxyRunConfig, val backends: List<NetworkBackend>) {
    init {
        require(backends.isNotEmpty()) { "backends: a network needs at least one" }
        val names = backends.map { it.name }
        names.forEach {
            require(NAME.matches(it) && it != RESERVED) {
                "invalid backend name \"${it.take(40)}\": use [a-z0-9][a-z0-9_-]{0,31}, not \"$RESERVED\""
            }
        }
        require(names.distinct().size == names.size) { "backend names must be unique: $names" }
        // plusElement: a Path is itself an Iterable<Path>, so `+` would append its segments.
        val artifactDirs = backends.map { it.server.artifactDir }.plusElement(proxy.artifactDir).map { it.toAbsolutePath().normalize() }
        require(artifactDirs.distinct().size == artifactDirs.size) { "every member needs its own artifactDir" }
        val ports = (backends.map { it.server.port } + proxy.port).filterNotNull()
        require(ports.distinct().size == ports.size) { "every member needs its own port: $ports" }
    }

    private companion object {
        // Names become bare TOML keys of [servers], where "try" is the order list itself.
        val NAME = Regex("[a-z0-9][a-z0-9_-]{0,31}")
        const val RESERVED = "try"
    }
}
