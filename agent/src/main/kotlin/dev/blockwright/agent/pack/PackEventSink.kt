package dev.blockwright.agent.pack

import dev.blockwright.protocol.message.PackStatus
import java.util.UUID

/** Where pack events go to the API; implementations cut the texts. */
interface PackEventSink {
    fun offered(offer: PackOffer)

    fun status(id: UUID, status: PackStatus, reason: String?)

    fun removed(id: UUID?)
}
