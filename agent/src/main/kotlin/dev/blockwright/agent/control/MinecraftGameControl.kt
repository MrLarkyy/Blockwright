package dev.blockwright.agent.control

import dev.blockwright.agent.capture.ScreenshotCapture
import dev.blockwright.agent.mixin.MinecraftAccessor
import dev.blockwright.agent.trace.MovementTracer
import dev.blockwright.protocol.message.ChunkCoord
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.EntityInfo
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.Suggest
import dev.blockwright.protocol.message.VisibleEntities
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.Entity
import kotlin.math.min

/**
 * [GameControl] on the real client. Movement-like requests only press keys or call the methods vanilla's own key
 * handling calls; nothing writes the position or sends a packet by itself. Client thread only.
 */
class MinecraftGameControl(
    private val client: () -> Minecraft?,
    private val mover: MoveToController,
    private val tracing: () -> Boolean,
    private val capture: ScreenshotCapture? = null,
) : GameControl {
    private val window = CommandWindow()
    private val poll = SuggestionPoll()

    override val inWorld: Boolean get() = client()?.let { it.player != null && it.level != null } == true

    override val canScreenshot: Boolean get() = capture != null

    override fun currentScreen(id: Long): CurrentScreen {
        val screen = client()?.gui?.screen() ?: return CurrentScreen(id)
        return CurrentScreen(id, ControlText.cap(screen.javaClass.simpleName), ControlText.cap(screen.title.string))
    }

    override fun playerState(id: Long): PlayerState {
        val (minecraft, player) = world()
        val velocity = player.deltaMovement
        return PlayerState(
            id, ControlText.cap(player.name.string, MAX_NAME), player.getUUID().toString(), player.x, player.y, player.z,
            player.yRot.toDouble(), player.xRot.toDouble(), velocity.x, velocity.y, velocity.z, player.onGround(),
            player.health.toDouble(), player.foodData.foodLevel, minecraft.gameMode?.playerMode?.serializedName ?: UNKNOWN,
            minecraft.level!!.dimension().identifier().toString(),
        )
    }

    override fun loadedChunks(id: Long): LoadedChunks {
        val (minecraft, player) = world()
        val level = minecraft.level!!
        val radius = min(minecraft.options.effectiveRenderDistance, MAX_CHUNK_RADIUS)
        val centerX = player.blockX shr CHUNK_SHIFT
        val centerZ = player.blockZ shr CHUNK_SHIFT
        val chunks = buildList {
            for (x in centerX - radius..centerX + radius) for (z in centerZ - radius..centerZ + radius) {
                // ClientLevel.hasChunk answers true for every chunk
                if (level.chunkSource.hasChunk(x, z)) add(ChunkCoord(x, z))
            }
        }
        return LoadedChunks(id, chunks)
    }

    override fun visibleEntities(request: GetVisibleEntities): VisibleEntities {
        val (minecraft, player) = world()
        val limit = request.radius.toDouble() * request.radius
        val nearest = minecraft.level!!.entitiesForRendering().asSequence()
            .filter { it !== player && !it.isRemoved }
            .map { it to it.distanceToSqr(player) }
            .filter { it.second <= limit }
            .sortedBy { it.second }
            .take(MAX_ENTITIES)
            .map { info(it.first) }
            .toList()
        return VisibleEntities(request.id, nearest)
    }

    override fun lookAt(request: LookAt) {
        val (_, player) = world()
        val dx = request.x - player.x
        val dy = request.y - player.eyeY
        val dz = request.z - player.z
        player.yRot = LookAngles.yaw(dx, dz)
        player.xRot = LookAngles.pitch(dx, dy, dz)
    }

    override fun use() = accessor().blockwrightStartUseItem()

    override fun attack() {
        accessor().blockwrightStartAttack()
    }

    override fun chat(message: String) = world().second.connection.sendChat(message)

    override fun command(request: Command, finished: (ControlMessage) -> Unit) {
        val connection = world().second.connection
        val rootInTree = connection.commands.root.getChild(CommandFeedback.root(request.command)) != null
        window.run(request, rootInTree, { connection.sendCommand(request.command) }, finished)
    }

    override fun suggest(request: Suggest, finished: (ControlMessage) -> Unit) {
        val connection = world().second.connection
        poll.start(request.id, finished) {
            val parse = connection.commands.parse(request.text, connection.suggestionsProvider)
            connection.commands.getCompletionSuggestions(parse).thenApply { SuggestionMapping.toMessage(request.id, it) }
        }
    }

    override fun systemMessage(line: SystemLine) = window.onMessage(line)

    override fun tick() {
        window.tick(inWorld)
        poll.tick(inWorld)
        capture?.tick(inWorld)
    }

    override fun screenshot(request: Screenshot, finished: (ControlMessage) -> Unit) {
        val capture = capture ?: throw ControlFailure(ErrorCode.UNSUPPORTED, "screenshots need the snapshot profile")
        world()
        capture.start(request, finished)
    }

    override fun moveTo(request: MoveTo, finished: (ControlMessage) -> Unit) {
        val (_, player) = world()
        if (tracing()) throw ControlFailure(ErrorCode.BUSY, "a movement trace is running")
        if (!mover.start(request, finished)) throw ControlFailure(ErrorCode.BUSY, "another move_to is running")
        mover.tick(LocalPlayerBody(player))
    }

    private fun accessor(): MinecraftAccessor = world().first as MinecraftAccessor

    private fun world(): Pair<Minecraft, LocalPlayer> {
        val minecraft = client()
        val player = minecraft?.player
        if (minecraft == null || player == null || minecraft.level == null) throw ControlFailure(ErrorCode.NOT_IN_WORLD, "the client is not in a world")
        return minecraft to player
    }

    private fun info(entity: Entity) = EntityInfo(
        entity.id, BuiltInRegistries.ENTITY_TYPE.getKey(entity.type).toString(), entity.getUUID().toString(),
        ControlText.cap(entity.name.string, MAX_NAME), entity.x, entity.y, entity.z,
    )

    private companion object {
        const val CHUNK_SHIFT = 4
        const val MAX_CHUNK_RADIUS = 24
        const val MAX_ENTITIES = 256
        const val MAX_NAME = 64
        const val UNKNOWN = "unknown"
    }
}
