package dev.blockwright.serverrunner

import java.nio.file.Path

class JvmProcessLauncher : ProcessLauncher {
    override fun launch(command: List<String>, workDir: Path): Process =
        ProcessBuilder(command)
            .directory(workDir.toFile())
            .redirectErrorStream(true)
            .also { removeForwardingSecrets(it.environment()) }
            .start()

    internal companion object {
        // Velocity and Paper let these override the secret in their config files.
        private val FORWARDING_SECRET_VARIABLES = listOf("VELOCITY_FORWARDING_SECRET", "PAPER_VELOCITY_SECRET")

        fun removeForwardingSecrets(environment: MutableMap<String, String>) {
            FORWARDING_SECRET_VARIABLES.forEach(environment::remove)
        }
    }
}
