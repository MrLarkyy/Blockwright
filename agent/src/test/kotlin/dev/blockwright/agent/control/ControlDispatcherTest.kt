package dev.blockwright.agent.control

import dev.blockwright.protocol.message.Attack
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.FeedbackLine
import dev.blockwright.protocol.message.Suggest
import dev.blockwright.protocol.message.SuggestionEntry
import dev.blockwright.protocol.message.Suggestions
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
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.Use
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
        listOf(Attack(6), Chat(7, "hi"), Command(8, "time set day", 0)).forEach(dispatcher::submit)
        dispatcher.drain()
        assertEquals(listOf("screen", "chunks", "entities", "look", "use", "attack", "chat:hi", "command:time set day"), game.calls)
        assertEquals(listOf(4L, 5L, 6L, 7L), replies.filterIsInstance<Done>().map { it.id })
        assertEquals(CommandResult(8, CommandStatus.SENT), replies.filterIsInstance<CommandResult>().single())
    }

    private fun command(ticks: Int = 20, id: Long = 1) {
        dispatcher.submit(Command(id, "gamemode creative", ticks))
        dispatcher.drain()
    }

    private fun say(text: String, key: String? = null, failure: Boolean = false) = game.systemMessage(SystemLine(text, key, failure))

    private fun ticks(count: Int) = repeat(count) { dispatcher.drain() }

    @Test
    fun `a command is answered five quiet ticks after its first feedback`(): Unit {
        command()
        ticks(2)
        say("Set own game mode to Creative", "commands.gamemode.success.self")
        ticks(4)
        assertTrue(replies.isEmpty())
        ticks(1)
        assertEquals(
            CommandResult(1, CommandStatus.OK, listOf(FeedbackLine("Set own game mode to Creative", "commands.gamemode.success.self"))),
            replies.single(),
        )
    }

    @Test
    fun `a later message restarts the settle time`(): Unit {
        command()
        say("a")
        ticks(4)
        say("b")
        ticks(4)
        assertTrue(replies.isEmpty())
        ticks(1)
        assertEquals(listOf(FeedbackLine("a"), FeedbackLine("b")), (replies.single() as CommandResult).feedback)
    }

    @Test
    fun `a silent command gets no_feedback after its feedbackTicks`(): Unit {
        command(ticks = 10)
        ticks(9)
        assertTrue(replies.isEmpty())
        ticks(1)
        assertEquals(CommandResult(1, CommandStatus.NO_FEEDBACK), replies.single())
    }

    @Test
    fun `a second command while a window is open is busy and the first still completes`(): Unit {
        command()
        command(id = 2)
        assertEquals(ErrorMessage(ErrorCode.BUSY, "another command is waiting for its feedback", 2), replies.single())
        ticks(20)
        assertEquals(CommandStatus.NO_FEEDBACK, (replies.last() as CommandResult).status)
        assertEquals(listOf("command:gamemode creative"), game.calls)
    }

    @Test
    fun `leaving the world ends the window with not_in_world`(): Unit {
        command()
        ticks(2)
        game.inWorld = false
        ticks(1)
        assertEquals(ErrorMessage(ErrorCode.NOT_IN_WORLD, "the player left the world", 1), replies.single())
        game.inWorld = true
        ticks(30)
        assertEquals(1, replies.size)
    }

    @Test
    fun `a command missing from the tree answers no_permission`(): Unit {
        game.rootInTree = false
        command()
        say("Unknown or incomplete command", "command.unknown.command", failure = true)
        ticks(5)
        assertEquals(CommandStatus.NO_PERMISSION, (replies.single() as CommandResult).status)
    }

    @Test
    fun `a suggest is answered when its future completes`(): Unit {
        dispatcher.submit(Suggest(1, "gamemode "))
        dispatcher.drain()
        ticks(3)
        assertTrue(replies.isEmpty())
        val answer = Suggestions(1, 9, 0, listOf(SuggestionEntry("creative")))
        game.suggestions.complete(answer)
        ticks(1)
        assertEquals(answer, replies.single())
    }

    @Test
    fun `a suggest nobody answers gives no_answer after 100 ticks`(): Unit {
        dispatcher.submit(Suggest(1, "gamemode "))
        dispatcher.drain()
        ticks(99)
        assertTrue(replies.isEmpty())
        ticks(1)
        assertEquals(ErrorCode.NO_ANSWER, (replies.single() as ErrorMessage).code)
        assertTrue(game.suggestions.isCancelled)
    }

    @Test
    fun `a second suggest while one waits is busy`(): Unit {
        dispatcher.submit(Suggest(1, "a"))
        dispatcher.submit(Suggest(2, "b"))
        dispatcher.drain()
        assertEquals(ErrorMessage(ErrorCode.BUSY, "another suggest is waiting for its answer", 2), replies.single())
        assertEquals(1, game.suggestionFutures.size)
        assertFalse(game.suggestions.isCancelled)
        val answer = Suggestions(1, 0, 1, listOf(SuggestionEntry("abc")))
        game.suggestions.complete(answer)
        ticks(1)
        assertEquals(answer, replies.last())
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

    @Test
    fun `a screenshot reaches the game and its reply is forwarded`(): Unit {
        dispatcher.submit(Screenshot(5, 640, 360))
        dispatcher.drain()
        assertEquals(listOf("screenshot:640x360"), game.calls)
        game.finish!!(Done(5))
        assertEquals(listOf<ControlMessage>(Done(5)), replies)
    }

    @Test
    fun `a screenshot on a profile that cannot take one is unsupported even outside a world`(): Unit {
        game.canScreenshot = false
        game.inWorld = false
        dispatcher.submit(Screenshot(5))
        dispatcher.drain()
        assertEquals(ErrorCode.UNSUPPORTED, (replies.single() as ErrorMessage).code)
        assertTrue(game.calls.isEmpty())
    }

    @Test
    fun `a screenshot outside a world is not_in_world`(): Unit {
        game.inWorld = false
        dispatcher.submit(Screenshot(5))
        dispatcher.drain()
        assertEquals(ErrorCode.NOT_IN_WORLD, (replies.single() as ErrorMessage).code)
    }
}
