package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Attack as AttackRequest
import dev.blockwright.protocol.message.Chat as ChatRequest
import dev.blockwright.protocol.message.Command as CommandRequest
import dev.blockwright.protocol.message.LookAt as LookAtRequest
import dev.blockwright.protocol.message.MoveTo as MoveToRequest
import dev.blockwright.protocol.message.Suggest as SuggestRequest
import dev.blockwright.protocol.message.Use as UseRequest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Something the client's player does. [request] throws [IllegalArgumentException] for values the protocol refuses. */
sealed interface SessionAction {
    fun request(id: Long): AgentRequest

    /** How long to wait for the answer, given the base wait. */
    fun timeout(base: Duration): Duration = base

    data class MoveTo(val x: Double, val y: Double, val z: Double, val tolerance: Double? = null, val timeoutTicks: Int? = null) : SessionAction {
        override fun request(id: Long) = MoveToRequest(
            id, x, y, z,
            tolerance ?: MoveToRequest.DEFAULT_TOLERANCE,
            timeoutTicks ?: MoveToRequest.DEFAULT_TIMEOUT_TICKS,
        )

        override fun timeout(base: Duration): Duration = base + TICK * (timeoutTicks ?: MoveToRequest.DEFAULT_TIMEOUT_TICKS)
    }

    data class LookAt(val x: Double, val y: Double, val z: Double) : SessionAction {
        override fun request(id: Long) = LookAtRequest(id, x, y, z)
    }

    data object Use : SessionAction {
        override fun request(id: Long) = UseRequest(id)
    }

    data object Attack : SessionAction {
        override fun request(id: Long) = AttackRequest(id)
    }

    data class Chat(val message: String) : SessionAction {
        override fun request(id: Long) = ChatRequest(id, message)
    }

    data class Command(val command: String, val feedbackTicks: Int? = null) : SessionAction {
        override fun request(id: Long) = CommandRequest(id, command, feedbackTicks ?: CommandRequest.DEFAULT_FEEDBACK_TICKS)

        override fun timeout(base: Duration): Duration = base + TICK * (feedbackTicks ?: CommandRequest.DEFAULT_FEEDBACK_TICKS)
    }

    data class Suggest(val text: String) : SessionAction {
        override fun request(id: Long) = SuggestRequest(id, text)

        override fun timeout(base: Duration): Duration = base + TICK * SUGGEST_GIVE_UP_TICKS
    }

    private companion object {
        val TICK = 50.milliseconds
        const val SUGGEST_GIVE_UP_TICKS = 100
    }
}
