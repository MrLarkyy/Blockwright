package dev.blockwright.agent.control

import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Attack
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.GetLoadedChunks
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.Suggest
import dev.blockwright.protocol.message.Use
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * Requests arrive on the transport's thread but touch the client only from [drain], which the client thread calls at the
 * end of each tick: nothing reaches Minecraft off-thread. More than [capacity] waiting requests are answered `busy`.
 */
class ControlDispatcher(
    private val game: Lazy<GameControl>,
    private val reply: (ControlMessage) -> Unit,
    private val capacity: Int = CAPACITY,
) {
    private val queue = ConcurrentLinkedQueue<AgentRequest>()
    private val waiting = AtomicInteger()

    fun submit(request: AgentRequest) {
        if (waiting.incrementAndGet() > capacity) {
            waiting.decrementAndGet()
            reply(ErrorMessage(ErrorCode.BUSY, "more than $capacity requests are waiting", request.id))
            return
        }
        queue.add(request)
    }

    fun drain() {
        game.value.tick()
        while (true) {
            val request = queue.poll() ?: return
            waiting.decrementAndGet()
            handle(request)
        }
    }

    private fun handle(request: AgentRequest) {
        try {
            val game = game.value
            if (request is Screenshot && !game.canScreenshot) throw ControlFailure(ErrorCode.UNSUPPORTED, "screenshots need the snapshot profile")
            if (!game.inWorld && request !is GetCurrentScreen) throw ControlFailure(ErrorCode.NOT_IN_WORLD, "the client is not in a world")
            execute(game, request)
        } catch (e: ControlFailure) {
            reply(ErrorMessage(e.code, e.message.orEmpty(), request.id))
        } catch (e: RuntimeException) {
            reply(ErrorMessage(ErrorCode.INTERNAL_ERROR, "request failed: ${e.javaClass.simpleName}", request.id))
        }
    }

    private fun execute(game: GameControl, request: AgentRequest) {
        when (request) {
            is GetCurrentScreen -> reply(game.currentScreen(request.id))
            is GetPlayerState -> reply(game.playerState(request.id))
            is GetLoadedChunks -> reply(game.loadedChunks(request.id))
            is GetVisibleEntities -> reply(game.visibleEntities(request))
            is LookAt -> done(request) { game.lookAt(request) }
            is Use -> done(request) { game.use() }
            is Attack -> done(request) { game.attack() }
            is Chat -> done(request) { game.chat(request.message) }
            is Command -> game.command(request, reply)
            is Suggest -> game.suggest(request, reply)
            is MoveTo -> game.moveTo(request, reply)
            is Screenshot -> game.screenshot(request, reply)
        }
    }

    private fun done(request: AgentRequest, action: () -> Unit) {
        action()
        reply(Done(request.id))
    }

    companion object {
        const val CAPACITY = 64
    }
}
