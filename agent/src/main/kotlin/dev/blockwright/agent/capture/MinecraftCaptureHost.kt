package dev.blockwright.agent.capture

import dev.blockwright.agent.logic.LogicCuts
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean

/** [CaptureHost] on the real client: the GUI is hidden and the window and main target resized for the one frame, then put back. */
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

    override fun beginRender(width: Int, height: Int) {
        val minecraft = client()
        val window = minecraft.window
        saved = Saved(window.width, window.height, minecraft.gui.hud.isHidden)
        if (!minecraft.gui.hud.isHidden) minecraft.gui.hud.toggle()
        resize(minecraft, width, height)
    }

    override fun endRender() {
        val minecraft = client()
        val before = saved ?: return
        saved = null
        try {
            resize(minecraft, before.width, before.height)
        } finally {
            if (minecraft.gui.hud.isHidden != before.hudHidden) minecraft.gui.hud.toggle()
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

    private class Saved(val width: Int, val height: Int, val hudHidden: Boolean)

    private companion object {
        const val DIRECTORY = "blockwright-screenshots"
    }
}
