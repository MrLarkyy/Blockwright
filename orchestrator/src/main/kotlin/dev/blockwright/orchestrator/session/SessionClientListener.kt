package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.pool.ClientEnd
import dev.blockwright.orchestrator.pool.ClientListener
import dev.blockwright.protocol.message.AgentEvent
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import dev.blockwright.protocol.message.ResourcePackOffered
import dev.blockwright.protocol.message.ResourcePackRemoved
import dev.blockwright.protocol.message.ResourcePackStatus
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
        if (end.key != null && end.key != ClientEnd.ACCOUNT_REJECTED_KEY && session.state != SessionState.ENDED) {
            // The pool ends the session on a refusal before this listener's own event handler runs, so the event is published here.
            bus.publish(session.id, EventPayload.Disconnected(end.detail, end.key))
        }
        finish(session, RefusalKeys.reason(end, session.identity.type), Texts.cut(end.detail))
    }

    private fun forward(event: AgentEvent) {
        if (session.state == SessionState.ENDED) return
        when (event) {
            is Joined -> {
                bus.publish(session.id, EventPayload.Joined(event.player))
                if (session.markReady()) bus.publish(session.id, EventPayload.SessionReady)
            }
            is Disconnected -> bus.publish(session.id, EventPayload.Disconnected(event.reason, event.key))
            is ScreenChanged -> bus.publish(session.id, EventPayload.ScreenChanged(event.screen))
            is Stopping -> bus.publish(session.id, EventPayload.Stopping(event.reason))
            is ResourcePackOffered -> bus.publish(
                session.id, EventPayload.ResourcePackOffered(event.id, event.url, event.hash, event.required, event.prompt),
            )
            is ResourcePackStatus -> bus.publish(
                session.id, EventPayload.ResourcePackStatus(event.id, event.status.name.lowercase(), event.reason),
            )
            is ResourcePackRemoved -> bus.publish(session.id, EventPayload.ResourcePackRemoved(event.id))
            is LevelLoading -> {
                val cause = LoadingScreens.cause(event, firstLoginSeen = event.trigger == LevelTrigger.LOGIN && !session.markFirstLogin())
                bus.publish(session.id, EventPayload.LoadingScreen(cause.wire, event.dimension, event.previousDimension))
            }
            is SystemMessage -> bus.publish(session.id, EventPayload.SystemMessage(event.text, event.key))
        }
    }
}
