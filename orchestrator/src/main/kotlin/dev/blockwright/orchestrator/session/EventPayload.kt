package dev.blockwright.orchestrator.session

/** What one event type carries; [toEvent] puts it into the flat wire shape of [ApiEvent], cutting server-provided texts. */
sealed interface EventPayload {
    val type: ApiEventType

    fun toEvent(seq: Long, session: String): ApiEvent

    data object SessionStarted : EventPayload {
        override val type = ApiEventType.SESSION_STARTED
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session)
    }

    data object SessionReady : EventPayload {
        override val type = ApiEventType.SESSION_READY
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session)
    }

    data class SessionEnded(val reason: String, val detail: String? = null) : EventPayload {
        override val type = ApiEventType.SESSION_ENDED
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session, reason = reason, detail = Texts.cut(detail))
    }

    data class Joined(val player: String? = null) : EventPayload {
        override val type = ApiEventType.JOINED
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session, player = Texts.cut(player))
    }

    data class Disconnected(val detail: String? = null, val key: String? = null) : EventPayload {
        override val type = ApiEventType.DISCONNECTED
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session, detail = Texts.cut(detail), key = Texts.cut(key))
    }

    data class ScreenChanged(val screen: String? = null) : EventPayload {
        override val type = ApiEventType.SCREEN_CHANGED
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session, screen = Texts.cut(screen))
    }

    data class Stopping(val detail: String? = null) : EventPayload {
        override val type = ApiEventType.STOPPING
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session, detail = Texts.cut(detail))
    }

    data class SystemMessage(val message: String? = null, val key: String? = null) : EventPayload {
        override val type = ApiEventType.SYSTEM_MESSAGE
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session, message = Texts.cut(message), key = Texts.cut(key))
    }

    data class ResourcePackOffered(
        val pack: String,
        val url: String,
        val hash: String,
        val required: Boolean,
        val prompt: String? = null,
    ) : EventPayload {
        override val type = ApiEventType.RESOURCE_PACK_OFFERED
        override fun toEvent(seq: Long, session: String) = ApiEvent(
            seq, type, session, pack = Texts.cut(pack), url = Texts.cut(url), hash = Texts.cut(hash), required = required, prompt = Texts.cut(prompt),
        )
    }

    data class ResourcePackStatus(val pack: String, val status: String, val detail: String? = null) : EventPayload {
        override val type = ApiEventType.RESOURCE_PACK_STATUS
        override fun toEvent(seq: Long, session: String) =
            ApiEvent(seq, type, session, detail = Texts.cut(detail), pack = Texts.cut(pack), status = status)
    }

    data class ResourcePackRemoved(val pack: String? = null) : EventPayload {
        override val type = ApiEventType.RESOURCE_PACK_REMOVED
        override fun toEvent(seq: Long, session: String) = ApiEvent(seq, type, session, pack = Texts.cut(pack))
    }

    data class LoadingScreen(val cause: String, val dimension: String, val previousDimension: String? = null) : EventPayload {
        override val type = ApiEventType.LOADING_SCREEN
        override fun toEvent(seq: Long, session: String) =
            ApiEvent(seq, type, session, cause = cause, dimension = Texts.cut(dimension), previousDimension = Texts.cut(previousDimension))
    }
}
