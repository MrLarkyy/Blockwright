package dev.blockwright.orchestrator.session

/** Who a session plays: a fixed offline name, the next free name of an offline pool, or a stored Microsoft account. */
sealed interface IdentityRequest {
    data class OfflineName(val name: String) : IdentityRequest

    data class OfflinePool(val pool: String) : IdentityRequest

    data class MicrosoftAccount(val account: String) : IdentityRequest
}
