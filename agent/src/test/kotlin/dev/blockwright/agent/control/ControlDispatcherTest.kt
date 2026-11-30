package dev.blockwright.agent.control

import dev.blockwright.protocol.message.Attack
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.GetLoadedChunks
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.Use
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ControlDispatcherTest {
    private val game = FakeGame()
    private val replies = mutableListOf<ControlMessage>()
    private val dispatcher = ControlDispatcher(lazy { game }, { replies += it })

    @Test
    fun `nothing touches the game before the client thread drains`(): Unit {
        dispatcher.submit(GetPlayerState(1))
        assertTrue(game.calls.isEmpty())
        assertTrue(replies.isEmpty())
        dispatcher.drain()
        assertEquals(listOf("state"), game.calls)
        assertEquals(1L, (replies.single() as dev.blockwright.protocol.message.PlayerState).id)
    }

    @Test
    fun `every request kind reaches its game call in order`(): Unit {
        listOf(
            GetCurrentScreen(1), GetLoadedChunks(2), GetVisibleEntities(3), LookAt(4, 1.0, 2.0, 3.0), Use(5),
        ).forEach(dispatcher::submit)
        dispatcher.drain()
        listOf(Attack(6), Chat(7, "hi"), Command(8, "time set day")).forEach(dispatcher::submit)
        dispatcher.drain()
        assertEquals(listOf("screen", "chunks", "entities", "look", "use", "attack", "chat:hi", "command:time set day"), game.calls)
        assertEquals(listOf(4L, 5L, 6L, 7L, 8L), replies.filterIsInstance<Done>().map { it.id })
    }

    @Test
    fun `outside a world only the screen query is answered`(): Unit {
        game.inWorld = false
        dispatcher.submit(GetCurrentScreen(1))
        dispatcher.submit(GetPlayerState(2))
        dispatcher.submit(Chat(3, "hi"))
        dispatcher.drain()
        assertEquals(CurrentScreen(1, "TitleScreen", "Title"), replies[0])
        assertEquals(listOf(ErrorCode.NOT_IN_WORLD, ErrorCode.NOT_IN_WORLD), replies.drop(1).map { (it as ErrorMessage).code })
        assertEquals(listOf("screen"), game.calls)
    }

    @Test
    fun `a refusal from the game becomes an error carrying the request id`(): Unit {
        game.failure = ControlFailure(ErrorCode.BUSY, "busy now")
        dispatcher.submit(Use(9))
        dispatcher.drain()
        assertEquals(ErrorMessage(ErrorCode.BUSY, "busy now", 9), replies.single())
    }

    @Test
    fun `an unexpected exception is answered without leaking its message and the drain goes on`(): Unit {
        game.failure = IllegalStateException("secret internals")
        dispatcher.submit(Use(1))
        dispatcher.submit(Attack(2))
        dispatcher.drain()
        val errors = replies.filterIsInstance<ErrorMessage>()
        assertEquals(listOf(1L, 2L), errors.map { it.id })
        assertEquals(listOf(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR), errors.map { it.code })
        assertTrue(errors.none { "secret" in it.message })
    }

    @Test
    fun `requests beyond the capacity are answered busy at once`(): Unit {
        val dispatcher = ControlDispatcher(lazy { game }, { replies += it }, capacity = 3)
        (1L..5L).forEach { dispatcher.submit(Use(it)) }
        assertEquals(listOf(4L, 5L), replies.filterIsInstance<ErrorMessage>().map { it.id })
        dispatcher.drain()
        assertEquals(3, game.calls.size)
        dispatcher.submit(Use(6))
        assertEquals(2, replies.filterIsInstance<ErrorMessage>().size)
    }

    @Test
    fun `a move_to is answered when the walk finishes, not when it starts`(): Unit {
        dispatcher.submit(MoveTo(1, 5.0, 64.0, 5.0))
        dispatcher.drain()
        assertTrue(replies.isEmpty())
        game.finish!!(Done(1))
        assertEquals(listOf<ControlMessage>(Done(1)), replies)
    }
}
