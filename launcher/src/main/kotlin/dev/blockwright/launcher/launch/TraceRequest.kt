package dev.blockwright.launcher.launch

import dev.blockwright.protocol.TraceScripts
import java.nio.file.Path

/** Asks the agent to play the built-in input [script] after the join and write the per-tick movement to [output]. */
data class TraceRequest(val output: Path, val script: String = TraceScripts.WALK_JUMP_STRAFE) {
    init {
        require(SCRIPT.matches(script)) { "invalid trace script name" }
    }

    companion object {
        private val SCRIPT = Regex("[a-z0-9-]{1,40}")
    }
}
