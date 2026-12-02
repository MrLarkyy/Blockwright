package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The PNG of request [id] is `blockwright-screenshots/<id>.png` in the agent's game directory, [bytes] long. [frames] were rendered for this
 * capture, [framesTotal] since start; [complete] is false when the world was still being meshed at the give-up point.
 */
@Serializable
@SerialName("screenshot_taken")
data class ScreenshotTaken(
    override val id: Long,
    val width: Int,
    val height: Int,
    val bytes: Long,
    val frames: Long,
    val framesTotal: Long,
    val complete: Boolean,
) : AgentReply {
    init {
        require(width in 1..Screenshot.MAX_WIDTH && height in 1..Screenshot.MAX_HEIGHT) { "size out of range" }
        require(bytes >= 0 && frames >= 0 && framesTotal >= frames) { "bytes and frame counts must be consistent" }
    }
}
