package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** What a [Screenshot] shows on top of the world; the defaults are the image without HUD. */
@Serializable
data class ScreenshotView(
    val hud: Boolean = false,
    val tabList: Boolean = false,
    val screen: Boolean = true,
    /** Null keeps the client's own GUI scale. */
    val guiScale: Int? = null,
    /** Menu slot index of the open container screen whose tooltip is drawn. */
    val tooltipSlot: Int? = null,
) {
    init {
        require(hud || !tabList) { "tabList needs hud" }
        require(screen || tooltipSlot == null) { "tooltipSlot needs screen" }
        require(tooltipSlot == null || tooltipSlot >= 0) { "tooltipSlot must not be negative" }
        require(guiScale == null || guiScale >= 1) { "guiScale must be at least 1" }
    }
}
