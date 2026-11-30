package dev.blockwright.agent.control

import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.EntityInfo
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.VisibleEntities

class FakeGame(override var inWorld: Boolean = true) : GameControl {
    val calls = mutableListOf<String>()
    var failure: RuntimeException? = null
    var entities: List<EntityInfo> = emptyList()
    var finish: ((ControlMessage) -> Unit)? = null

    private fun record(call: String) {
        calls += call
        failure?.let { throw it }
    }

    override fun currentScreen(id: Long): CurrentScreen = CurrentScreen(id, "TitleScreen", "Title").also { record("screen") }

    override fun playerState(id: Long) = PlayerState(id, "Bot", "uuid", 1.0, 2.0, 3.0, 0.0, 0.0, 0.0, 0.0, 0.0, true, 20.0, 20, "survival", "minecraft:overworld").also { record("state") }

    override fun loadedChunks(id: Long) = LoadedChunks(id, emptyList()).also { record("chunks") }

    override fun visibleEntities(request: GetVisibleEntities) = VisibleEntities(request.id, entities).also { record("entities") }

    override fun lookAt(request: LookAt) = record("look")

    override fun use() = record("use")

    override fun attack() = record("attack")

    override fun chat(message: String) = record("chat:$message")

    override fun command(command: String) = record("command:$command")

    override fun moveTo(request: MoveTo, finished: (ControlMessage) -> Unit) {
        record("move")
        finish = finished
    }
}
