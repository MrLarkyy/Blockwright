package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The server pushed a resource pack; [url] has no credentials, [hash] is the server's text as sent (may be empty or malformed). */
@Serializable
@SerialName("resource_pack_offered")
data class ResourcePackOffered(
    val id: String,
    val url: String,
    val hash: String,
    val required: Boolean,
    val prompt: String? = null,
) : AgentEvent {
    init {
        MessageRules.packId("id", id)
        MessageRules.packText("url", url, MessageRules.MAX_TEXT)
        MessageRules.packText("hash", hash, MessageRules.MAX_PACK_HASH)
        if (prompt != null) MessageRules.packText("prompt", prompt, MessageRules.MAX_TEXT)
    }
}
