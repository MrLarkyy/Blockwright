package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.GetLoadedChunks
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.GetVisibleEntities

/** Something read from the client's world. [request] throws [IllegalArgumentException] for values the protocol refuses. */
sealed interface SessionQuery {
    fun request(id: Long): AgentRequest

    data object PlayerState : SessionQuery {
        override fun request(id: Long) = GetPlayerState(id)
    }

    data object LoadedChunks : SessionQuery {
        override fun request(id: Long) = GetLoadedChunks(id)
    }

    data class VisibleEntities(val radius: Int? = null) : SessionQuery {
        override fun request(id: Long) = GetVisibleEntities(id, radius ?: GetVisibleEntities.DEFAULT_RADIUS)
    }

    data object CurrentScreen : SessionQuery {
        override fun request(id: Long) = GetCurrentScreen(id)
    }
}
