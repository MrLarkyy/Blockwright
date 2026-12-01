package dev.blockwright.agent.pack

import dev.blockwright.protocol.message.PackStatus
import java.util.UUID

/** Where the statuses go on the server connection; [connection] is the token [ResourcePackHandler.offer] was given. */
fun interface PackStatusSink {
    fun send(connection: Any, id: UUID, status: PackStatus)
}
