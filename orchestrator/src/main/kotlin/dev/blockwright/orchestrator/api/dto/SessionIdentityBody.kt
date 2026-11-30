package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionIdentity
import kotlinx.serialization.Serializable

/** The identity of a session as answered: its [type] and where the name came from; never anything secret. */
@Serializable
data class SessionIdentityBody(val type: String, val pool: String? = null, val account: String? = null) {
    companion object {
        fun of(identity: SessionIdentity) = SessionIdentityBody(identity.type.wire, identity.pool, identity.account)
    }
}
