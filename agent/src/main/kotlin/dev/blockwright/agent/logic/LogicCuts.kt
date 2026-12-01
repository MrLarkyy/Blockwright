package dev.blockwright.agent.logic

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * What the logic profile leaves out of the resource reload, and the evidence that it did: reload listeners that
 * only feed rendering or audio are not registered, and every lookup of a render or sound asset is counted.
 * Game data (languages, registries, recipes, tags) and everything ticks or physics read stay untouched.
 * The snapshot profile drops the render listeners only until its first screenshot asks for them
 * ([wantRenderResources]); sound listeners stay dropped in every profile that cuts.
 */
object LogicCuts {
    private val SOUND_PACKAGES = listOf("net.minecraft.client.sounds.")

    /** Listener packages that hold only render state. */
    private val RENDER_PACKAGES = listOf(
        "net.minecraft.client.renderer.",
        "net.minecraft.client.resources.model.",
        "net.minecraft.client.resources.palette.",
        "net.minecraft.client.gui.font.",
        // Particle sprites come from the atlases above; particle creation is cut as well.
        "net.minecraft.client.particle.",
    )

    /** Render listeners that live outside those packages (colour maps, GPU warn list). */
    private val DROPPED_CLASSES = setOf(
        "net.minecraft.client.resources.GrassColorReloadListener",
        "net.minecraft.client.resources.FoliageColorReloadListener",
        "net.minecraft.client.resources.DryFoliageColorReloadListener",
    )

    private val ASSET_DIRECTORIES = listOf("textures", "models", "blockstates", "items", "atlases", "sounds")
    private const val SOUNDS_INDEX = "sounds.json"

    private val assetReads = AtomicLong()
    private val blockedSoundLoads = AtomicLong()
    private val renderWanted = AtomicBoolean()

    /** With [renderResources] the render listeners are kept; sound listeners never are. */
    fun keepsListener(className: String, renderResources: Boolean = false): Boolean {
        val outer = className.substringBefore('$')
        if (SOUND_PACKAGES.any { outer.startsWith(it) }) return false
        return renderResources || (outer !in DROPPED_CLASSES && RENDER_PACKAGES.none { outer.startsWith(it) })
    }

    /** True once a screenshot needed the render assets: from then on every reload keeps the render listeners. */
    val renderResourcesWanted: Boolean get() = renderWanted.get()

    /** Returns true when this call flipped the flag, so the caller reloads the resources once. */
    fun wantRenderResources(): Boolean = renderWanted.compareAndSet(false, true)

    internal fun resetRenderResources() = renderWanted.set(false)

    /** A resource path (`textures/block/stone.png`) or listed directory (`textures`) of a render or sound asset. */
    fun isRenderAsset(path: String): Boolean =
        path == SOUNDS_INDEX || ASSET_DIRECTORIES.any { path == it || path.startsWith("$it/") }

    fun recordLookup(path: String) {
        if (isRenderAsset(path)) assetReads.incrementAndGet()
    }

    fun recordBlockedSoundLoad() {
        blockedSoundLoads.incrementAndGet()
    }

    val assetReadCount: Long get() = assetReads.get()

    val blockedSoundLoadCount: Long get() = blockedSoundLoads.get()
}
