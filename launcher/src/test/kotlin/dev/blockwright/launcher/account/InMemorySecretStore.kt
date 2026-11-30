package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import java.util.concurrent.ConcurrentHashMap

class InMemorySecretStore : SecretStore {
    val values = ConcurrentHashMap<String, String>()

    override fun put(key: String, secret: Secret) {
        values[key] = secret.reveal()
    }

    override fun get(key: String): Secret? = values[key]?.let(::Secret)

    override fun delete(key: String) {
        values.remove(key)
    }
}
