package dev.blockwright.orchestrator.session

import java.util.UUID

/** The resolved identity of a session: [name] and [uuid] as the server sees them, [pool] when the name came from one, [account] for Microsoft. */
data class SessionIdentity(
    val type: IdentityType,
    val name: String,
    val uuid: UUID,
    val pool: String? = null,
    val account: String? = null,
)
