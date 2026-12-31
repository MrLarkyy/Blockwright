package dev.blockwright.agent.capture

import dev.blockwright.protocol.message.Screenshot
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

    /**
     * A frame drawn now shows every visible section of the received chunks: the occlusion graph is settled, nothing is
     * queued for meshing and no visible section is dirty, unmeshed or still fading in. Limit: a section already meshed
     * that is still being recompiled after a block change counts as drawn.
     */
    fun sectionsReady(): Boolean

    /** A loading overlay is still drawn over the world (the reload future completes while it fades out). */
    val overlayShown: Boolean

    /**
     * Moves the view to the request's camera, if it has one, before meshing, and parks the cursor where it hovers
     * nothing on an open screen; [restore] undoes both. Throws `ControlFailure` when the camera cannot be drawn from
     * where it is.
     */
    fun prepare(request: Screenshot)

    /** Places the request's free camera again, as the player may have moved; throws like [prepare]. */
    fun followCamera(request: Screenshot)

    /** Puts the client's own view back; also after a failed [prepare] or without one. */
    fun restore()

    /**
     * Sets the GUI up as the view asks and sizes the main render target; [endRender] undoes both, also after a failed begin,
     * and may be called without one. Throws `ControlFailure` when the view cannot be drawn.
     */
    fun beginRender(request: Screenshot)

    fun endRender()

    /** Copies the main render target; [onImage] or [onFailure] follows on the client thread, possibly some frames later. */
    fun readback(onImage: (CapturedImage) -> Unit, onFailure: (String) -> Unit)
}
