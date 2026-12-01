package dev.blockwright.agent.pack

import java.util.UUID

/** One `ClientboundResourcePackPushPacket` without Minecraft types; every text is the server's, untrusted. */
data class PackOffer(val id: UUID, val url: String, val hash: String, val required: Boolean, val prompt: String?)
