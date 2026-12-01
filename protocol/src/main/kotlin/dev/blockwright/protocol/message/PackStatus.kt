package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The status a client reports for a resource pack, as the vanilla protocol names it. */
@Serializable
enum class PackStatus {
    @SerialName("accepted") ACCEPTED,
    @SerialName("downloaded") DOWNLOADED,
    @SerialName("successfully_loaded") SUCCESSFULLY_LOADED,
    @SerialName("declined") DECLINED,
    @SerialName("failed_download") FAILED_DOWNLOAD,
    @SerialName("invalid_url") INVALID_URL,
    @SerialName("discarded") DISCARDED,
    @SerialName("failed_reload") FAILED_RELOAD,
}
