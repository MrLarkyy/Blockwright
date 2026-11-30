package dev.blockwright.orchestrator.control

/** WebSocket close codes of the control channel; 4000-4999 are ours. */
object CloseCodes {
    const val NORMAL = 1000
    const val GOING_AWAY = 1001
    const val UNSUPPORTED = 1003
    const val TOO_BIG = 1009
    const val HANDSHAKE_REQUIRED = 4000
    const val VERSION_MISMATCH = 4001
}
