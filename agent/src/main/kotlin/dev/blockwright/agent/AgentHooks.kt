package dev.blockwright.agent

import com.mojang.renderpearl.api.device.GpuBackend
import dev.blockwright.agent.capture.CameraPose
import dev.blockwright.agent.capture.CameraResolver
import dev.blockwright.agent.capture.CaptureOverrides
import dev.blockwright.agent.control.LevelLoadReporter
import dev.blockwright.agent.control.OptionsMoveKeys
import dev.blockwright.agent.control.SystemMessages
import dev.blockwright.agent.display.SrgbFallback
import dev.blockwright.agent.logic.BodyChunks
import dev.blockwright.agent.logic.HeadlessDisplay
import dev.blockwright.agent.logic.HeadlessFrame
import dev.blockwright.agent.logic.LogicCuts
import dev.blockwright.agent.logic.gpu.NoopGpuBackend
import dev.blockwright.agent.pack.PackOffer
import dev.blockwright.protocol.AgentProperties
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.Connection
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket
import net.minecraft.network.protocol.game.ClientboundLoginPacket
import net.minecraft.network.protocol.game.ClientboundRespawnPacket
import net.minecraft.world.phys.AABB
import org.joml.Quaternionf
import org.joml.Vector3f
import org.lwjgl.sdl.SDLVideo

/**
 * The only entry points of the mixins: each mixin hooks one place in the client and calls one function here,
 * which decides from the profile. Nothing is cut in the reference profile; the snapshot profile cuts what logic cuts
 * except the GPU, keeps a hidden real window and renders only while a screenshot is taken; error boxes are replaced by
 * status lines in every launcher profile.
 */
object AgentHooks {
    private val cutsNonRender: Boolean get() = Agent.profile.cutsNonRender
    private val cutsGpu: Boolean get() = Agent.profile.cutsGpu
    private val capturing: Boolean get() = Agent.capture?.active == true

    private val srgbFallback = SrgbFallback(
        srgbAttribute = SDLVideo.SDL_GL_FRAMEBUFFER_SRGB_CAPABLE,
        openGlWindowFlag = SDLVideo.SDL_WINDOW_OPENGL,
        setAttribute = { attribute, value -> SDLVideo.SDL_GL_SetAttribute(attribute, value) },
        createWindow = { title, width, height, flags -> SDLVideo.SDL_CreateWindow(title, width, height, flags) },
        status = { Agent.status.takeIf { Agent.profile != AgentProfile.NONE } },
    )

    @JvmStatic
    fun beforeSdlInit() {
        if (cutsGpu) HeadlessDisplay.configure()
    }

    /** A driven client takes input only from the API, and the person's desktop cursor is not touched. */
    @JvmStatic
    @JvmOverloads
    fun blocksPhysicalInput(profile: AgentProfile = Agent.profile): Boolean = profile.cutsNonRender

    /** A driven client shows no window, so no taskbar entry and no focus either. */
    @JvmStatic
    @JvmOverloads
    fun windowFlags(flags: Long, profile: AgentProfile = Agent.profile): Long =
        if (profile.cutsNonRender) flags or SDLVideo.SDL_WINDOW_HIDDEN else flags

    /** The dummy video driver creates no Cocoa application, so macOS has no window menu to edit. */
    @JvmStatic
    @JvmOverloads
    fun skipsWindowMenu(profile: AgentProfile = Agent.profile): Boolean = profile.cutsGpu

    /** Null keeps Minecraft's own backends (OpenGL, Vulkan). */
    @JvmStatic
    fun replacementBackends(): Array<GpuBackend>? = if (cutsGpu) arrayOf(NoopGpuBackend()) else null

    @JvmStatic
    fun skipsRender(): Boolean = cutsGpu || (cutsNonRender && !capturing)

    /** The snapshot client shows nothing between screenshots: no blit into the window, no swap. */
    @JvmStatic
    fun skipsPresent(): Boolean = cutsNonRender && !cutsGpu && !capturing

    @JvmStatic
    fun onFrameRendered() = Agent.frames.onRendered()

    /** False while a capture's view leaves the open screen out. */
    @JvmStatic
    fun drawsScreen(): Boolean = !CaptureOverrides.hidesScreen

    /** Null keeps the game's own mouse position. */
    @JvmStatic
    fun cursorX(): Double? = CaptureOverrides.cursor?.first

    @JvmStatic
    fun cursorY(): Double? = CaptureOverrides.cursor?.second

    /** Null keeps the camera where the client put it. */
    @JvmStatic
    fun cameraPose(): CameraPose? = CaptureOverrides.pose

    @JvmStatic
    fun rollCamera(pose: CameraPose, rotation: Quaternionf, forwards: Vector3f, up: Vector3f, left: Vector3f) =
        CameraResolver.roll(pose.roll, rotation, forwards, up, left)

    /** The player's body is left out when the camera is inside it. */
    @JvmStatic
    fun showsBody(pose: CameraPose, body: AABB): Boolean = !body.contains(pose.x, pose.y, pose.z)

    @JvmStatic
    fun fieldOfView(own: Float): Float = CaptureOverrides.fov ?: own

    /** End of every frame loop pass, rendered or skipped: the capture state machine advances here. */
    @JvmStatic
    fun onFrameEnd() {
        Agent.capture?.onFrameEnd()
    }

    @JvmStatic
    fun onSkippedExtract() = HeadlessFrame.onSkippedExtract(Minecraft.getInstance())

    @JvmStatic
    fun keepsReloadListener(listener: Any): Boolean = !cutsGpu || LogicCuts.keepsListener(listener.javaClass.name)

    /** The snapshot profile registers every listener and leaves the render ones out of each reload until a screenshot wants them. */
    @JvmStatic
    fun <T : Any> reloadListeners(listeners: List<T>): List<T> {
        if (!cutsNonRender || cutsGpu) return listeners
        val wanted = LogicCuts.renderResourcesWanted
        return listeners.filter { LogicCuts.keepsListener(it.javaClass.name, wanted) }
    }

    @JvmStatic
    fun recordResourceLookup(path: String) = LogicCuts.recordLookup(path)

    /** True when the sound library must not load. */
    @JvmStatic
    fun blocksSoundLibrary(): Boolean {
        if (!cutsNonRender) return false
        LogicCuts.recordBlockedSoundLoad()
        return true
    }

    /** True when the skin lookup must be answered with the default skin: an offline identity has no profile to fetch. */
    @JvmStatic
    fun blocksSkinLookup(): Boolean = SkinLookups.onLookup()

    /** True when the Realms feature-flag call must not be made: a bot has no use for it, and it would carry the access token to Mojang. */
    @JvmStatic
    fun blocksRealms(): Boolean = cutsNonRender

    @JvmStatic
    fun withAccessToken(args: Array<String>): Array<String> =
        AccessTokenArgs.apply(args, System.getenv(AgentProperties.ACCESS_TOKEN_ENV))

    @JvmStatic
    fun cutsParticles(): Boolean = cutsNonRender

    /** In logic and snapshot the level is ready once the chunks under the player arrived; there is no section to compile. */
    @JvmStatic
    fun playerChunkReceived(level: ClientLevel, player: LocalPlayer): Boolean {
        if (!cutsNonRender) return false
        val box = player.boundingBox
        // ClientLevel.hasChunk answers true for every chunk; only the chunk source knows what arrived. A player ticked
        // before that falls through the missing ground and ends up inside it.
        return BodyChunks.all(box.minX, box.maxX, box.minZ, box.maxZ, level.chunkSource::hasChunk)
    }

    @JvmStatic
    fun onTickEnd(minecraft: Minecraft) = ClientTicker.onTickEnd(minecraft)

    @JvmStatic
    fun beforeKeyboardInput() {
        val options = Minecraft.getInstance().options
        val tracer = Agent.tracer?.takeIf { it.isActive }
        if (tracer != null) tracer.beforeInput(options) else Agent.mover.apply(OptionsMoveKeys(options))
    }

    /** True when Minecraft's blocking error box must not be shown (a launcher-started client has nobody to click it). */
    @JvmStatic
    fun replacesErrorBox(message: String?): Boolean = Agent.startupFailures.replacesErrorBox(message)

    @JvmStatic
    fun onWindowInitFailed(message: String?) = Agent.startupFailures.onWindowInitFailed(message)

    /** After Minecraft's OpenGL window failed: the window without the sRGB request, or 0 to keep the failure. */
    @JvmStatic
    fun openGlWindowWithoutSrgb(title: String, width: Int, height: Int, flags: Long): Long =
        srgbFallback.retryWithoutSrgb(title, width, height, flags)

    @JvmStatic
    fun onSystemMessage(message: Component, chat: Boolean) = SystemMessages.received(message, chat)

    @JvmStatic
    fun onLogin(packet: ClientboundLoginPacket) {
        Agent.control?.levelLoading(LevelLoadReporter.login(packet.commonPlayerSpawnInfo().dimension().identifier().toString()))
    }

    /** Runs before the old player is replaced: its level is the dimension left. */
    @JvmStatic
    fun onRespawn(packet: ClientboundRespawnPacket) {
        val player = Minecraft.getInstance().player
        val event = LevelLoadReporter.respawn(
            dimension = packet.commonPlayerSpawnInfo().dimension().identifier().toString(),
            previous = player?.level()?.dimension()?.identifier()?.toString(),
            dead = player?.isDeadOrDying ?: false,
        )
        Agent.control?.levelLoading(event)
    }

    /** True when the agent answered the pack itself: vanilla's prompt would never be answered by a bot. */
    @JvmStatic
    fun onResourcePackPush(connection: Connection, packet: ClientboundResourcePackPushPacket): Boolean {
        val packs = Agent.resourcePacks() ?: return false
        val prompt = packet.prompt().map { it.string }.orElse(null)
        packs.offer(connection, PackOffer(packet.id(), packet.url(), packet.hash(), packet.required(), prompt))
        return true
    }

    @JvmStatic
    fun onResourcePackPop(connection: Connection, packet: ClientboundResourcePackPopPacket): Boolean {
        val packs = Agent.resourcePacks() ?: return false
        packs.pop(connection, packet.id().orElse(null))
        return true
    }

    @JvmStatic
    fun afterPlayerTick(player: LocalPlayer) {
        Agent.tracer?.takeIf { it.isActive }?.afterPlayerTick(player, Minecraft.getInstance().options)
    }
}
