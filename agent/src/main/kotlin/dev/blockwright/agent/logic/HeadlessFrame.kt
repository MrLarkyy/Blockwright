package dev.blockwright.agent.logic

import dev.blockwright.agent.mixin.LoadingOverlayAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.LoadingOverlay
import net.minecraft.util.Util

/**
 * A skipped frame (the logic profile, and the snapshot profile between screenshots): Minecraft's frame loop keeps its
 * window update, input, picking and frame limiter, but render-state extraction and rendering do not run. Besides drawing,
 * extraction starts the fade-in clock of a loading overlay, without which a later reload (`fadeIn`) never completes, and
 * removes an overlay whose reload finished (its completion callback already ran in the overlay's tick). Both are done
 * here so reloads, the first screen and the quick-play join proceed.
 */
object HeadlessFrame {
    private const val NOT_FADING = -1L

    fun onSkippedExtract(minecraft: Minecraft) {
        val overlay = minecraft.gui.overlay() as? LoadingOverlay ?: return
        val fade = overlay as LoadingOverlayAccessor
        if (fade.blockwrightFadeInStart() == NOT_FADING) fade.blockwrightSetFadeInStart(Util.getMillis())
        if (fade.blockwrightFadeOutStart() != NOT_FADING) minecraft.gui.setOverlay(null)
    }
}
