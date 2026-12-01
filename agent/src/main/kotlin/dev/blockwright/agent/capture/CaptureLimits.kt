package dev.blockwright.agent.capture

/** How long a capture waits for each step; a step that takes longer ends the capture (meshing: with what is meshed so far). */
data class CaptureLimits(
    val maxMeshingFrames: Int = 300,
    val maxReadbackFrames: Int = 600,
    val reloadTimeoutMillis: Long = 90_000,
)
