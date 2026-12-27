package dev.blockwright.serverrunner

import java.nio.file.Path

/** The one way this module builds a child process, so none of them inherits the caller's forwarding secrets. */
internal object ChildProcessBuilder {
    // Velocity and Paper let these override the secret in their config files.
    private val FORWARDING_SECRET_VARIABLES = listOf("VELOCITY_FORWARDING_SECRET", "PAPER_VELOCITY_SECRET")

    fun create(command: List<String>, workDir: Path): ProcessBuilder =
        ProcessBuilder(command)
            .directory(workDir.toFile())
            .redirectErrorStream(true)
            .also { builder -> FORWARDING_SECRET_VARIABLES.forEach(builder.environment()::remove) }
}
