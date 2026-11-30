package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.pool.ClientEnd
import dev.blockwright.orchestrator.pool.ClientListener
import dev.blockwright.protocol.message.AgentEvent
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.ScreenChanged
import dev.blockwright.protocol.message.Stopping
import dev.blockwright.protocol.message.SystemMessage

/** Turns what happens to one session's client into session state and bus events. */
internal class SessionClientListener(
    private val session: Session,
    private val bus: EventBus,
    private val finish: (Session, EndReason, String?) -> Unit,
) : ClientListener {
    override fun linked(link: AgentLink) {
        session.announced.await()
        session.link = link
        link.onEvent(::forward)
    }

    override fun ended(end: ClientEnd) {
        session.announced.await()
        finish(session, EndReason.of(end.kind), Texts.cut(end.detail))
    }

    private fun forward(event: AgentEvent) {
        if (session.state == SessionState.ENDED) return
        when (event) {
            is Joined -> {
                bus.publish(ApiEventType.JOINED, session.id, player = event.player)
                if (session.markReady()) bus.publish(ApiEventType.SESSION_READY, session.id)
            }
            is Disconnected -> bus.publish(ApiEventType.DISCONNECTED, session.id, detail = event.reason)
            is ScreenChanged -> bus.publish(ApiEventType.SCREEN_CHANGED, session.id, screen = event.screen)
            is Stopping -> bus.publish(ApiEventType.STOPPING, session.id, detail = event.reason)
            is SystemMessage -> bus.publish(ApiEventType.SYSTEM_MESSAGE, session.id, message = event.text, key = event.key)
        }
    }
}
