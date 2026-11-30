package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret

/** The Microsoft tokens of a sign-in or a refresh; [refresh] is null when the service did not rotate it. */
class MsaTokens(val access: Secret, val refresh: Secret?, val expiresInSeconds: Long) {
    override fun toString(): String = "MsaTokens(expiresIn=$expiresInSeconds)"
}
