package dev.blockwright.agent.capture

/** What the mixins answer while a capture draws frames; client thread only. */
object CaptureOverrides {
    /** The mouse position in scaled GUI pixels the screen is told; null keeps the real mouse. */
    var cursor: Pair<Double, Double>? = null

    var hidesScreen = false

    /** [cursor] and this are set from before meshing until the capture is over, unlike what [clear] drops after the frame. */
    var pose: CameraPose? = null

    var fov: Float? = null

    fun clear() {
        hidesScreen = false
    }
}
