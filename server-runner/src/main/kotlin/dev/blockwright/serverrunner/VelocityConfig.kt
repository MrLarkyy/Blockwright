package dev.blockwright.serverrunner

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * Writes `velocity.toml`, `forwarding.secret` and the metrics opt-out for a loopback, offline-mode proxy with modern
 * forwarding.
 * Backends are (name, loopback port) pairs; their order is the order players are sent to them. Names must be valid
 * TOML bare keys.
 */
internal object VelocityConfig {
    private const val SECRET_FILE = "forwarding.secret"

    fun render(port: Int, backends: List<Pair<String, Int>>): String {
        val servers = backends.joinToString("") { (name, backendPort) -> "$name = \"127.0.0.1:$backendPort\"\n" }
        val tryOrder = backends.joinToString(", ") { (name, _) -> "\"$name\"" }
        // An absent [forced-hosts] makes Velocity use its built-in hosts, which name servers that do not exist here.
        return """
            |config-version = "2.9"
            |bind = "127.0.0.1:$port"
            |online-mode = false
            |force-key-authentication = false
            |player-info-forwarding-mode = "modern"
            |forwarding-secret-file = "$SECRET_FILE"
            |
            |[servers]
            |${servers}try = [$tryOrder]
            |
            |[forced-hosts]
            |
            |[advanced]
            |login-ratelimit = 0
            |
            |[packet-limiter]
            |interval = 7
            |packets-per-second = -1
            |bytes-per-second = -1
            |decompressed-bytes-per-second = 5242880
            |
        """.trimMargin()
    }

    fun write(runDir: Path, port: Int, secret: ForwardingSecret, backends: List<Pair<String, Int>>) {
        Files.writeString(runDir.resolve(SECRET_FILE), secret.value())
        Files.writeString(runDir.resolve("velocity.toml"), render(port, backends))
        val bStats = Files.createDirectories(runDir.resolve("plugins").resolve("bStats"))
        // Metrics are switched off here, not in velocity.toml. Without a uuid Velocity rewrites the file, enabled.
        Files.writeString(bStats.resolve("config.txt"), "enabled=false\nserver-uuid=${UUID.randomUUID()}\n")
    }
}
