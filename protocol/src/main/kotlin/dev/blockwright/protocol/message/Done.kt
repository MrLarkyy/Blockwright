package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The request [id] has been carried out. */
@Serializable
@SerialName("done")
data class Done(override val id: Long) : AgentReply
