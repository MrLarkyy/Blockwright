package dev.blockwright.agent.control

import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.EntityInfo
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.Suggest
import dev.blockwright.protocol.message.Suggestions
import dev.blockwright.protocol.message.VisibleEntities
import java.util.concurrent.CompletableFuture

class FakeGame(override var inWorld: Boolean = true, override var canScreenshot: Boolean = true) : GameControl {
    val calls = mutableListOf<String>()
    var failure: RuntimeException? = null
    var entities: List<EntityInfo> = emptyList()
    var finish: ((ControlMessage) -> Unit)? = null
    var rootInTree = true
    val suggestionFutures = mutableListOf<CompletableFuture<Suggestions>>()
    val suggestions: CompletableFuture<Suggestions> get() = suggestionFutures.last()
    private val window = CommandWindow()
    private val poll = SuggestionPoll()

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

    override fun command(request: Command, finished: (ControlMessage) -> Unit) {
        window.run(request, rootInTree, { record("command:${request.command}") }, finished)
    }

    override fun suggest(request: Suggest, finished: (ControlMessage) -> Unit) {
        record("suggest:${request.text}")
        poll.start(request.id, finished) { CompletableFuture<Suggestions>().also { suggestionFutures += it } }
    }

    override fun systemMessage(line: SystemLine) = window.onMessage(line)

    override fun tick() {
        window.tick(inWorld)
        poll.tick(inWorld)
    }

    override fun screenshot(request: Screenshot, finished: (ControlMessage) -> Unit) {
        record("screenshot:${request.width}x${request.height}")
        finish = finished
    }

    override fun moveTo(request: MoveTo, finished: (ControlMessage) -> Unit) {
        record("move")
        finish = finished
    }
}
