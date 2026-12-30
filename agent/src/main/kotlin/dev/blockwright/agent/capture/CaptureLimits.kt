package dev.blockwright.agent.capture

/**
 * How long a capture waits. [totalTimeoutMillis] is the one deadline from the request on (reload included) and must stay
 * clearly below the orchestrator's screenshot timeout; meshing and the reload stop [renderReserveMillis] earlier so the
 * render and the readback still fit. Meshing that runs out of time or frames ends with what is meshed so far.
 * The world counts as meshed only after [settleFrames] frames in a row said so: the game's answer is true before the
 * first frames have queued anything. At the image size it has to say so [imageFrames] frames in a row, within the same
 * frame and time bound, because the resize rebuilds what is visible.
 */
data class CaptureLimits(
    val settleFrames: Int = 20,
    val imageFrames: Int = 2,
    val maxMeshingFrames: Int = 300,
    val maxReadbackFrames: Int = 600,
    val totalTimeoutMillis: Long = 100_000,
    val renderReserveMillis: Long = 20_000,
) {
    val meshingDeadlineMillis: Long get() = totalTimeoutMillis - renderReserveMillis
}
