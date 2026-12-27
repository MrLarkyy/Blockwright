package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.CameraView
import dev.blockwright.protocol.message.ScreenshotView

/** What a caller wants to see in a screenshot; a null size is the default one. */
data class ScreenshotOptions(
    val width: Int? = null,
    val height: Int? = null,
    val view: ScreenshotView = ScreenshotView(),
    val camera: CameraView? = null,
)
