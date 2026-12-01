package dev.blockwright.agent.pack

import dev.blockwright.agent.control.ControlClient
import dev.blockwright.protocol.message.PackStatus
import java.util.UUID

/** Forwards pack events to the control link once there is one (a client without a control endpoint drops them). */
class ControlPackEvents(private val control: () -> ControlClient?) : PackEventSink {
    override fun offered(offer: PackOffer) {
        control()?.packOffered(offer.id, PackUrls.withoutUserInfo(offer.url), offer.hash, offer.required, offer.prompt)
    }

    override fun status(id: UUID, status: PackStatus, reason: String?) {
        control()?.packStatus(id, status, reason)
    }

    override fun removed(id: UUID?) {
        control()?.packRemoved(id)
    }
}
