package dev.blockwright.agent.control

/** The walker as [MoveToController] sees it; turning is the only thing it may change. */
interface MoveBody {
    val x: Double
    val z: Double
    val onGround: Boolean
    val horizontalCollision: Boolean

    fun faceYaw(degrees: Float)
}
