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
            bus.publish(ApiEventType.DISCONNECTED, session.id, detail = end.detail, key = end.key)
        }
        finish(session, RefusalKeys.reason(end, session.identity.type), Texts.cut(end.detail))
    }

    private fun forward(event: AgentEvent) {
        if (session.state == SessionState.ENDED) return
        when (event) {
            is Joined -> {
                bus.publish(ApiEventType.JOINED, session.id, player = event.player)
                if (session.markReady()) bus.publish(ApiEventType.SESSION_READY, session.id)
            }
            is Disconnected -> bus.publish(ApiEventType.DISCONNECTED, session.id, detail = event.reason, key = event.key)
            is ScreenChanged -> bus.publish(ApiEventType.SCREEN_CHANGED, session.id, screen = event.screen)
            is Stopping -> bus.publish(ApiEventType.STOPPING, session.id, detail = event.reason)
            is ResourcePackOffered -> bus.publish(
                ApiEventType.RESOURCE_PACK_OFFERED, session.id, pack = event.id, url = event.url, hash = event.hash, required = event.required, prompt = event.prompt,
            )
            is ResourcePackStatus -> bus.publish(
                ApiEventType.RESOURCE_PACK_STATUS, session.id, pack = event.id, status = event.status.name.lowercase(), detail = event.reason,
            )
            is ResourcePackRemoved -> bus.publish(ApiEventType.RESOURCE_PACK_REMOVED, session.id, pack = event.id)
            is LevelLoading -> {
                val cause = LoadingScreens.cause(event, firstLoginSeen = event.trigger == LevelTrigger.LOGIN && !session.markFirstLogin())
                bus.publish(
                    ApiEventType.LOADING_SCREEN, session.id, cause = cause.wire, dimension = event.dimension, previousDimension = event.previousDimension,
                )
            }
            is SystemMessage -> bus.publish(ApiEventType.SYSTEM_MESSAGE, session.id, message = event.text, key = event.key)
        }
    }
}
