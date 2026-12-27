package dev.blockwright.agent.capture

import dev.blockwright.agent.control.ControlFailure
import dev.blockwright.agent.logic.LogicCuts
import dev.blockwright.agent.mixin.AbstractContainerScreenAccessor
import dev.blockwright.protocol.message.ErrorCode
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import dev.blockwright.protocol.message.Screenshot as ScreenshotRequest

/** [CaptureHost] on the real client: the GUI is set up as the view asks and the window and main target resized for the one frame, then put back. */
class MinecraftCaptureHost(private val client: () -> Minecraft) : CaptureHost {
    private val loaded = AtomicBoolean()
    private var saved: Saved? = null

    override val directory: Path get() = client().gameDirectory.toPath().resolve(DIRECTORY)

    override val resourcesLoaded: Boolean get() = loaded.get()

    override fun reloadResources(): CompletableFuture<*> {
        LogicCuts.wantRenderResources()
        return client().reloadResourcePacks().thenRun { loaded.set(true) }
    }

    override fun sectionsReady(): Boolean = client().levelRenderer.hasRenderedAllSections()

    override val overlayShown: Boolean get() = client().gui.overlay() != null

    override fun beginRender(request: ScreenshotRequest) {
        val minecraft = client()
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

    private companion object {
        const val DIRECTORY = "blockwright-screenshots"
        const val SLOT_CENTER = 8
    }
}
