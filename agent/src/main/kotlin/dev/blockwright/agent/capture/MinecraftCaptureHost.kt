package dev.blockwright.agent.capture

import dev.blockwright.agent.control.ControlFailure
import dev.blockwright.agent.logic.LogicCuts
import dev.blockwright.agent.mixin.AbstractContainerScreenAccessor
import dev.blockwright.protocol.message.CameraMode
import dev.blockwright.protocol.message.CameraView
import dev.blockwright.protocol.message.ErrorCode
import net.minecraft.client.CameraType
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.BlockPos
import net.minecraft.world.inventory.Slot
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import dev.blockwright.protocol.message.Screenshot as ScreenshotRequest

/** [CaptureHost] on the real client: the GUI is set up as the view asks and the window and main target resized for the one frame, then put back. */
class MinecraftCaptureHost(private val client: () -> Minecraft) : CaptureHost {
    private val loaded = AtomicBoolean()
    private var saved: Saved? = null
    private var savedCameraType: CameraType? = null
    private var savedHover: SavedHover? = null
    private val visibleSections = VisibleSections()
    private var lastBlocker: String? = null
    private val log = LoggerFactory.getLogger(MinecraftCaptureHost::class.java)

    override val directory: Path get() = client().gameDirectory.toPath().resolve(DIRECTORY)

    override val resourcesLoaded: Boolean get() = loaded.get()

    override fun reloadResources(): CompletableFuture<*> {
        LogicCuts.wantRenderResources()
        return client().reloadResourcePacks().thenRun { loaded.set(true) }
    }

    override fun sectionsReady(): Boolean {
        val blocker = visibleSections.blocker(client())
        if (blocker != null && blocker != lastBlocker) log.debug("screenshot waits: {}", blocker)
        lastBlocker = blocker
        return blocker == null
    }

    override val overlayShown: Boolean get() = client().gui.overlay() != null

    override fun prepare(request: ScreenshotRequest) {
        val minecraft = client()
        parkCursor(minecraft)
        request.camera?.let { apply(minecraft, it) }
        // the game's own check for a stale graph does not see CaptureOverrides.fov
        minecraft.levelRenderer.sectionOcclusionGraph().invalidate()
    }

    private fun apply(minecraft: Minecraft, camera: CameraView) {
        if (savedCameraType == null) savedCameraType = minecraft.options.cameraType
        // third person draws the body and no first-person hand, which a free camera needs too
        minecraft.options.cameraType = when (camera.mode) {
            CameraMode.FIRST_PERSON -> CameraType.FIRST_PERSON
            CameraMode.THIRD_PERSON_FRONT -> CameraType.THIRD_PERSON_FRONT
            CameraMode.THIRD_PERSON_BACK, CameraMode.FREE -> CameraType.THIRD_PERSON_BACK
        }
        CaptureOverrides.fov = camera.fov
        place(minecraft, camera)
    }

    /**
     * No frame of a capture may see the real mouse. The hovered slot is set aside, not hovered away from: a screen that
     * sees its hover end tells the server so (a bundle does).
     */
    private fun parkCursor(minecraft: Minecraft) {
        val screen = minecraft.gui.screen() as? AbstractContainerScreen<*>
        if (screen != null) {
            val accessor = screen as AbstractContainerScreenAccessor
            savedHover = SavedHover(accessor, accessor.blockwrightHoveredSlot())
            accessor.blockwrightSetHoveredSlot(null)
        }
        CaptureOverrides.cursor = OFF_SCREEN
    }

    override fun restore() {
        CaptureOverrides.cursor = null
        savedHover?.let { it.screen.blockwrightSetHoveredSlot(it.slot) }
        savedHover = null
        CaptureOverrides.pose = null
        CaptureOverrides.fov = null
        val before = savedCameraType ?: return
        savedCameraType = null
        client().options.cameraType = before
    }

    /** Resolved again before the frame: a relative camera follows the player, and the chunk or block may have changed. */
    private fun place(minecraft: Minecraft, camera: CameraView) {
        if (camera.mode != CameraMode.FREE) return
        val player = minecraft.player
        val level = minecraft.level
        if (player == null || level == null) throw ControlFailure(ErrorCode.NOT_IN_WORLD, "the player is not in a level")
        val eye = player.eyePosition
        val pose = CameraResolver.resolve(camera, eye.x, eye.y, eye.z, player.yRot, player.xRot)
        val position = Vec3(pose.x, pose.y, pose.z)
        val block = BlockPos.containing(position)
        // ClientLevel.hasChunk answers true for every position, so ask the chunk cache itself
        val chunk = level.chunkSource.getChunk(block.x shr CHUNK_SHIFT, block.z shr CHUNK_SHIFT, ChunkStatus.FULL, false)
        if (chunk == null) cameraUnavailable("is in a chunk the client has not loaded", pose)
        val state = level.getBlockState(block)
        val nearPlane = AABB.ofSize(position, NEAR_PLANE, NEAR_PLANE, NEAR_PLANE)
        if (state.renderShape != RenderShape.INVISIBLE && state.isViewBlocking(level, block, nearPlane)) cameraUnavailable("is inside a block", pose)
        CaptureOverrides.pose = pose
    }

    private fun cameraUnavailable(reason: String, pose: CameraPose): Nothing =
        throw ControlFailure(ErrorCode.CAMERA_UNAVAILABLE, "the camera at %.2f %.2f %.2f %s".format(Locale.ROOT, pose.x, pose.y, pose.z, reason))

    override fun followCamera(request: ScreenshotRequest) {
        request.camera?.let { place(client(), it) }
    }

    override fun beginRender(request: ScreenshotRequest) {
        val minecraft = client()
        followCamera(request)
        val window = minecraft.window
        val view = request.view
        saved = Saved(window.width, window.height, minecraft.gui.hud.isHidden, minecraft.options.keyPlayerList.isDown)
        setHudHidden(minecraft, !view.hud)
        if (view.tabList) minecraft.options.keyPlayerList.setDown(true)
        CaptureOverrides.hidesScreen = !view.screen
        resize(minecraft, request.width, request.height)
        // both after the resize, which recomputes the scale from the user's option and lays the screen out again
        view.guiScale?.let { scaleGui(minecraft, it) }
        view.tooltipSlot?.let { pointAtSlot(minecraft, it) }
    }

    override fun endRender() {
        val minecraft = client()
        val before = saved ?: return
        saved = null
        CaptureOverrides.clear()
        try {
            resize(minecraft, before.width, before.height)
        } finally {
            try {
                minecraft.options.keyPlayerList.setDown(before.tabKeyDown)
            } finally {
                setHudHidden(minecraft, before.hudHidden)
            }
        }
    }

    override fun readback(onImage: (CapturedImage) -> Unit, onFailure: (String) -> Unit) {
        try {
            Screenshot.takeScreenshot(client().gameRenderer.mainRenderTarget()) { image -> onImage(NativeCapturedImage(image)) }
        } catch (e: RuntimeException) {
            onFailure(e.javaClass.simpleName)
        }
    }

    private fun resize(minecraft: Minecraft, width: Int, height: Int) {
        val window = minecraft.window
        window.width = width
        window.height = height
        minecraft.gameRenderer.resize(width, height)
        minecraft.resizeGui()
    }

    private fun setHudHidden(minecraft: Minecraft, hidden: Boolean) {
        if (minecraft.gui.hud.isHidden != hidden) minecraft.gui.hud.toggle()
    }

    private fun scaleGui(minecraft: Minecraft, scale: Int) {
        val window = minecraft.window
        if (window.calculateScale(scale, false) != scale) {
            throw ControlFailure(ErrorCode.INTERNAL_ERROR, "guiScale $scale does not fit ${window.width}x${window.height}")
        }
        window.setGuiScale(scale)
        minecraft.gui.screen()?.resize(window.guiScaledWidth, window.guiScaledHeight)
    }

    private fun pointAtSlot(minecraft: Minecraft, index: Int) {
        val screen = minecraft.gui.screen() as? AbstractContainerScreen<*> ?: noTooltip("no container screen is open")
        val slot = screen.menu.slots.getOrNull(index) ?: noTooltip("the screen has no slot $index")
        if (!slot.isActive || !slot.hasItem()) noTooltip("slot $index shows no item")
        if (!screen.menu.carried.isEmpty) noTooltip("the cursor carries an item")
        val origin = screen as AbstractContainerScreenAccessor
        CaptureOverrides.cursor = Pair(
            (origin.blockwrightLeftPos() + slot.x + SLOT_CENTER).toDouble(),
            (origin.blockwrightTopPos() + slot.y + SLOT_CENTER).toDouble(),
        )
    }

    private fun noTooltip(message: String): Nothing = throw ControlFailure(ErrorCode.NO_TOOLTIP, message)

    private class Saved(val width: Int, val height: Int, val hudHidden: Boolean, val tabKeyDown: Boolean)

    private class SavedHover(val screen: AbstractContainerScreenAccessor, val slot: Slot?)

    private companion object {
        val OFF_SCREEN = Pair(-10_000.0, -10_000.0)
        const val DIRECTORY = "blockwright-screenshots"
        const val SLOT_CENTER = 8
        const val CHUNK_SHIFT = 4
        const val NEAR_PLANE = 0.1
    }
}
