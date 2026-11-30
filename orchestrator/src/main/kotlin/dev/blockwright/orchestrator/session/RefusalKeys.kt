package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.pool.ClientEnd

/**
 * Tells a refused join from other start failures by the translation key the client reported. A server that wants
 * authentication makes the client fail its own login (`disconnect.loginFailedInfo`, with a suffix for the cause) or
 * kicks it (`multiplayer.disconnect.unverified_username`); for an offline identity that means the server is online-mode,
 * for a Microsoft one it means the account was not accepted.
 */
object RefusalKeys {
    private const val LOGIN_FAILED = "disconnect.loginFailedInfo"
    private const val UNVERIFIED = "multiplayer.disconnect.unverified_username"

    fun reason(end: ClientEnd, identity: IdentityType): EndReason {
        val key = end.key ?: return EndReason.of(end.kind)
        val refusal = key == LOGIN_FAILED || key.startsWith("$LOGIN_FAILED.") || key == UNVERIFIED
        return when {
            identity == IdentityType.MICROSOFT && (refusal || key == ClientEnd.ACCOUNT_REJECTED_KEY) -> EndReason.ACCOUNT_REJECTED
            identity == IdentityType.OFFLINE && refusal -> EndReason.ONLINE_MODE_REQUIRED
            else -> EndReason.of(end.kind)
        }
    }
}
