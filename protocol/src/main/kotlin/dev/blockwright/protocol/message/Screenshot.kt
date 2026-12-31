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
    val view: ScreenshotView = ScreenshotView(),
    /** Null keeps the client's own view. */
    val camera: CameraView? = null,
) : AgentRequest {
    init {
        require(width in MIN_SIDE..MAX_WIDTH) { "width must be $MIN_SIDE-$MAX_WIDTH" }
        require(height in MIN_SIDE..MAX_HEIGHT) { "height must be $MIN_SIDE-$MAX_HEIGHT" }
        val scale = view.guiScale ?: 1
        // the client silently lowers a scale that does not fit, which would change the layout asked for
        require(scale == 1 || (width / scale >= MIN_SCALED_WIDTH && height / scale >= MIN_SCALED_HEIGHT)) {
            "guiScale $scale needs at least ${MIN_SCALED_WIDTH}x$MIN_SCALED_HEIGHT scaled pixels"
        }
    }

    companion object {
        const val DEFAULT_WIDTH = 854
        const val DEFAULT_HEIGHT = 480
        const val MIN_SIDE = 16
        const val MAX_WIDTH = 3840
        const val MAX_HEIGHT = 2160
        private const val MIN_SCALED_WIDTH = 320
        private const val MIN_SCALED_HEIGHT = 240
    }
}
