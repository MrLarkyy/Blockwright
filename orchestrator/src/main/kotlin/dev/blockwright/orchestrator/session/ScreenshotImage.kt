package dev.blockwright.orchestrator.session

/** A taken screenshot in its answer format; [frames] rendered for it of [framesTotal] since the client started, [complete] false when the world was not fully meshed. */
class ScreenshotImage(val bytes: ByteArray, val format: ImageFormat, val frames: Long, val framesTotal: Long, val complete: Boolean)
