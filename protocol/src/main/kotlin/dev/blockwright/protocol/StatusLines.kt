package dev.blockwright.protocol

/** The console status lines the agent writes and the launcher reads. */
object StatusLines {
    const val PREFIX = "BLOCKWRIGHT_AGENT"
    const val STARTING = "starting"
    const val JOINED = "joined"
    const val FAILED = "failed"
    const val DISCONNECTED = "disconnected"
    const val TRACED = "traced"
    const val STOPPING = "stopping"
    const val TRACING = "tracing"
    const val ALERT = "alert"
    const val CONTROL = "control"
}
