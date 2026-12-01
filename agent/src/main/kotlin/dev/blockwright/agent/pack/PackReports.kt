package dev.blockwright.agent.pack

import dev.blockwright.protocol.message.PackStatus
import java.util.UUID

/** What the control link takes for resource packs; [packOffered] expects a URL already free of credentials. */
interface PackReports {
    fun packOffered(id: UUID, url: String, hash: String, required: Boolean, prompt: String?)

    fun packStatus(id: UUID, status: PackStatus, reason: String?)

    fun packRemoved(id: UUID?)
}
