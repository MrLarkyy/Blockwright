package dev.blockwright.agent.capture

import java.nio.file.Path
import java.util.concurrent.CompletableFuture

/** What a capture needs from the client; every call is on the client thread. */
interface CaptureHost {
    /** Where the PNG files go (`<gameDir>/blockwright-screenshots`). */
    val directory: Path

    /** True once the render assets are loaded (a profile that never cut them is always loaded). */
    val resourcesLoaded: Boolean

    /** Asks for the render assets and reloads the resources; completes when the reload finished. */
    fun reloadResources(): CompletableFuture<*>

    /** The world around the player is meshed and visible */
    fun sectionsReady(): Boolean

    /** A loading overlay is still drawn over the world (the reload future completes while it fades out). */
    val overlayShown: Boolean

    /** Hides the GUI and sizes the main render target; [endRender] undoes both and may be called without a begin. */
    fun beginRender(width: Int, height: Int)

    fun endRender()

    /** Copies the main render target; [onImage] or [onFailure] follows on the client thread, possibly some frames later. */
    fun readback(onImage: (CapturedImage) -> Unit, onFailure: (String) -> Unit)
}
