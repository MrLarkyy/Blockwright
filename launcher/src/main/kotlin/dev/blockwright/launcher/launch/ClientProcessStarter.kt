package dev.blockwright.launcher.launch

import java.nio.file.Path

/**
 * Starts the client JVM. stdout and stderr must arrive merged on [Process.getInputStream] and stdin must stay a
 * pipe: closing it is the client's stop signal. [environment] is added to the inherited one.
 */
fun interface ClientProcessStarter {
    fun start(command: List<String>, workDir: Path, environment: Map<String, String>): Process

    companion object {
        val JVM = ClientProcessStarter { command, workDir, environment ->
            ProcessBuilder(command).directory(workDir.toFile()).redirectErrorStream(true)
                .apply { environment().putAll(environment) }.start()
        }
    }
}
