package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Render one frame offscreen at the size; answered by [ScreenshotTaken] (the PNG is a file in the agent's game directory), `unsupported` outside the snapshot profile. */
@Serializable
@SerialName("screenshot")
data class Screenshot(
    override val id: Long,
    val width: Int = DEFAULT_WIDTH,
    val height: Int = DEFAULT_HEIGHT,
) : AgentRequest {
    init {
        require(width in MIN_SIDE..MAX_WIDTH) { "width must be $MIN_SIDE-$MAX_WIDTH" }
        require(height in MIN_SIDE..MAX_HEIGHT) { "height must be $MIN_SIDE-$MAX_HEIGHT" }
    }

    companion object {
        const val DEFAULT_WIDTH = 854
        const val DEFAULT_HEIGHT = 480
        const val MIN_SIDE = 16
        const val MAX_WIDTH = 3840
        const val MAX_HEIGHT = 2160
    }
}
