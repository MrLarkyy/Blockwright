package dev.blockwright.agent.capture

/** What the mixins answer while a capture's frame is drawn; client thread only. */
object CaptureOverrides {
    /** The mouse position in scaled GUI pixels the screen is told; null keeps the real mouse. */
    var cursor: Pair<Double, Double>? = null

    var hidesScreen = false

    /** Set from before meshing until the capture is over, unlike what [clear] drops after the frame. */
    var pose: CameraPose? = null

    var fov: Float? = null

    fun clear() {
        cursor = null
        hidesScreen = false
    }
}
