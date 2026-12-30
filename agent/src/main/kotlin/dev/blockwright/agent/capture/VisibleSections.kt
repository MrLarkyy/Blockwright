package dev.blockwright.agent.capture

import dev.blockwright.agent.mixin.LevelExtractorAccessor
import dev.blockwright.agent.mixin.SectionOcclusionGraphAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.SectionUpdateTracker
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.chunk.CompiledSectionMesh
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection
import net.minecraft.core.SectionPos
import net.minecraft.util.Util
import net.minecraft.world.level.chunk.status.ChunkStatus

/** What keeps the client from drawing every visible section of the received chunks; read on the client thread. */
class VisibleSections {
    /** The first condition that does not hold yet, or null when a frame drawn now is whole. */
    fun blocker(minecraft: Minecraft): String? {
        val renderer = minecraft.levelRenderer
        val level = minecraft.level ?: return "no level"
        val dispatcher = renderer.sectionRenderDispatcher() ?: return "no section dispatcher"
        if (renderer.viewArea() == null) return "no view area"
        val extractor = (minecraft.levelExtractor as Any) as LevelExtractorAccessor
        val tracker = extractor.blockwrightSectionUpdateTracker() ?: return "no section update tracker"
        val graph = (renderer.sectionOcclusionGraph() as Any) as SectionOcclusionGraphAccessor
        // in this order: a full update clears its flag when it starts and asks for a frustum update when it ends
        if (graph.blockwrightNeedsFullUpdate()) return "occlusion graph needs a full update"
        if (graph.blockwrightFullUpdateTask()?.isDone != true) return "occlusion graph is being rebuilt"
        if (graph.blockwrightNeedsFrustumUpdate().get()) return "occlusion graph needs a frustum update"
        if (!dispatcher.isQueueEmpty) return "sections are queued for meshing"
        val now = Util.getMillis()
        val fadeMillis = Util.toMillis(minecraft.options.chunkSectionFadeInTime().get())
        for (section in renderer.visibleSections()) {
            val state = state(level, tracker, section, now, fadeMillis)
            if (state.pending) return "section ${SectionPos.of(section.sectionNode).toShortString()} is pending: $state"
        }
        return null
    }

    private fun state(level: ClientLevel, tracker: SectionUpdateTracker, section: RenderSection, now: Long, fadeMillis: Long): SectionState {
        val node = section.sectionNode
        return SectionState(
            dirty = tracker.getDirtyState(node)?.isDirty == true,
            compiled = section.sectionMesh.get() !== CompiledSectionMesh.UNCOMPILED,
            neighboursReceived = neighboursReceived(level, SectionPos.x(node), SectionPos.z(node)),
            visibility = section.getVisibility(now, fadeMillis),
        )
    }

    /** Not the game's `hasAllNeighbors`: that one also wants the light, and a chunk waiting for light is still coming. */
    private fun neighboursReceived(level: ClientLevel, x: Int, z: Int): Boolean =
        (-1..1).all { dx -> (-1..1).all { dz -> (dx == 0 && dz == 0) || level.chunkSource.getChunk(x + dx, z + dz, ChunkStatus.FULL, false) != null } }
}
