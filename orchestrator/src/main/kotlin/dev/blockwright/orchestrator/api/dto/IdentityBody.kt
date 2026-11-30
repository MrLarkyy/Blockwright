package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.IdentityRequest
import dev.blockwright.orchestrator.session.IdentityType
import kotlinx.serialization.Serializable

/** The `identity` of a create-session request: [type] says which one of [name], [pool] or [account] must be set. */
@Serializable
data class IdentityBody(
    val type: String,
    val name: String? = null,
    val pool: String? = null,
    val account: String? = null,
) {
    fun toRequest(): IdentityRequest {
        val given = listOfNotNull(name, pool, account).size
        require(given == 1) { "identity needs exactly one of name, pool or account" }
        return when (type) {
            IdentityType.OFFLINE.wire -> when {
                name != null -> IdentityRequest.OfflineName(name)
                pool != null -> IdentityRequest.OfflinePool(pool)
                else -> throw IllegalArgumentException("an offline identity takes name or pool, not account")
            }
            IdentityType.MICROSOFT.wire -> IdentityRequest.MicrosoftAccount(requireNotNull(account) { "a microsoft identity takes account only" })
            else -> throw IllegalArgumentException("identity type must be offline or microsoft")
        }
    }
}
