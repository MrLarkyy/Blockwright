package dev.blockwright.serverrunner

import java.nio.file.Files
import java.nio.file.Path

/** Writes the `config/paper-global.yml` part that makes a backend accept Velocity's modern forwarding. */
internal object PaperForwarding {
    fun render(secret: ForwardingSecret): String =
        // No _version: Paper assumes its own latest, a pinned one would be wrong for other builds.
        // Quoted: a hex secret such as 12e45 would otherwise load as a number.
        """
        |proxies:
        |  velocity:
        |    enabled: true
        |    online-mode: false
        |    secret: "${secret.value()}"
        |
        """.trimMargin()

    fun write(runDir: Path, secret: ForwardingSecret): Path {
        val config = Files.createDirectories(runDir.resolve("config"))
        return Files.writeString(config.resolve("paper-global.yml"), render(secret))
    }
}
