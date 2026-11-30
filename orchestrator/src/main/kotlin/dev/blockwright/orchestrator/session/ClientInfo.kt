package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.pool.ClientHealth

/** One pooled client and the session it serves, if any. */
data class ClientInfo(val id: String, val session: String?, val health: ClientHealth, val pid: Long?)
