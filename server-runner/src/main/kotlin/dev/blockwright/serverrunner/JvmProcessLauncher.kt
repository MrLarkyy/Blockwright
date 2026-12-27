package dev.blockwright.serverrunner

import java.nio.file.Path

class JvmProcessLauncher : ProcessLauncher {
    override fun launch(command: List<String>, workDir: Path): Process =
        ChildProcessBuilder.create(command, workDir).start()
}
