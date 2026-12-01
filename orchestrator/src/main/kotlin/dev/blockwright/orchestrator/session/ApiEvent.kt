package dev.blockwright.orchestrator.session

import kotlinx.serialization.Serializable

/**
 * One event on the stream. [seq] grows by one per event server-wide. Only the fields of the type are set:
 * [reason] and [detail] on `session_ended`, [player] on `joined`, [detail] and [key] on `disconnected`, [detail] on `stopping`, [screen] on `screen_changed`,
 * [message] and [key] on `system_message`, [pack] [url] [hash] [required] and [prompt] on `resource_pack_offered`,
 * [pack] [status] and, for a failed download, [detail] on `resource_pack_status`, [pack] (absent: all) on `resource_pack_removed`,
 * [cause] [dimension] and, when known, [previousDimension] on `loading_screen`.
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
    val pack: String? = null,
    val url: String? = null,
    val hash: String? = null,
    val required: Boolean? = null,
    val status: String? = null,
    val prompt: String? = null,
    val cause: String? = null,
    val dimension: String? = null,
    val previousDimension: String? = null,
)
