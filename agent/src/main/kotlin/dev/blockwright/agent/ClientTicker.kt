package dev.blockwright.agent

import com.mojang.blaze3d.systems.RenderSystem
import dev.blockwright.agent.control.LocalPlayerBody
import dev.blockwright.agent.control.SystemMessages
import dev.blockwright.agent.logic.LogicCuts
import dev.blockwright.agent.mixin.DisconnectedScreenAccessor
import dev.blockwright.protocol.StatusLines
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.DisconnectedScreen
import org.lwjgl.sdl.SDLVideo

/**
 * Watches the end of every client tick and reports the join: `joined` on the first tick with a level, a player and
 * no screen; `failed` (before the join) or `disconnected` (after it) when the disconnected screen opens, with the
 * reason the client shows and the first translation key in it; the control link hears of a refusal before the join too. Client thread only.
 */
object ClientTicker {
    private var joined = false
    private var ended = false

    fun onTickEnd(minecraft: Minecraft) {
        if (Agent.client == null) Agent.client = minecraft
        if (Agent.profile == AgentProfile.NONE) return
        val screen = minecraft.gui.screen()
        val player = minecraft.player
        if (!joined && minecraft.level != null && player != null && screen == null) {
            joined = true
            Agent.status.emit(StatusLines.JOINED, joinedFields(minecraft))
            Agent.control?.joined(minecraft.user.name)
        }
        // A trace starts once the player stands on the ground: the first ticks after a join may still settle the
        // spawn position, and how many depends on when the loading screen closed, not on game logic.
        if (joined && player != null && player.onGround()) Agent.tracer?.begin(player)
        if (!ended && screen is DisconnectedScreen) {
            ended = true
            Agent.resetResourcePacks()
            val component = (screen as DisconnectedScreenAccessor).blockwrightDetails().reason()
            val reason = component.string
            val key = SystemMessages.keyOf(component)
            Agent.status.emit(if (joined) StatusLines.DISCONNECTED else StatusLines.FAILED, buildMap { put("reason", reason); key?.let { put("key", it) } })
            Agent.control?.disconnected(reason, key)
        }
        if (player == null) Agent.mover.cancel("the player left the world") else if (Agent.mover.isActive) Agent.mover.tick(LocalPlayerBody(player))
        Agent.control?.onClientTick(minecraft)
    }

    private fun joinedFields(minecraft: Minecraft): Map<String, Any?> = mapOf(
        "profile" to Agent.profile.property,
        "player" to minecraft.user.name,
        "video" to (SDLVideo.SDL_GetCurrentVideoDriver() ?: "none"),
        "gpu" to RenderSystem.getDevice().deviceInfo.backendName(),
        "sound" to if (Agent.profile.cutsNonRender) "off" else "on",
        "assetReads" to LogicCuts.assetReadCount,
        "soundLoadsBlocked" to LogicCuts.blockedSoundLoadCount,
        "skinLookupsBlocked" to SkinLookups.blockedCount,
    )
}
