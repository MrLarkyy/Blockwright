package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret

/** The user's OS secret store: one secret per key, never written anywhere else. */
interface SecretStore {
    fun put(key: String, secret: Secret)

    fun get(key: String): Secret?

    fun delete(key: String)

    companion object {
        const val SERVICE = "blockwright"

        fun refreshTokenKey(uuid: java.util.UUID): String = "$SERVICE/msa/$uuid"
    }
}
