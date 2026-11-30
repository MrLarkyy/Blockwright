package dev.blockwright.orchestrator.session

import kotlinx.serialization.Serializable

/**
 * One event on the stream. [seq] grows by one per event server-wide. Only the fields of the type are set:
 * [reason] and [detail] on `session_ended`, [player] on `joined`, [detail] and [key] on `disconnected`, [detail] on `stopping`, [screen] on `screen_changed`,
 * [message] and [key] on `system_message`.
 */
@Serializable
data class ApiEvent(
    val seq: Long,
    val type: ApiEventType,
    val session: String,
    val reason: String? = null,
    val detail: String? = null,
    val player: String? = null,
    val screen: String? = null,
    val message: String? = null,
    val key: String? = null,
)
