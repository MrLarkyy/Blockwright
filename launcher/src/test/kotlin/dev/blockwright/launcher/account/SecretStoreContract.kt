package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

/** What every [SecretStore] must do; a subclass supplies the store. */
abstract class SecretStoreContract {
    protected abstract fun store(): SecretStore

    protected val key = SecretStore.refreshTokenKey(UUID.randomUUID())
    private val other = SecretStore.refreshTokenKey(UUID.randomUUID())

    @AfterEach
    fun cleanUp() {
        store().delete(key)
        store().delete(other)
    }

    @Test
    fun aStoredSecretComesBack() {
        store().put(key, Secret(TOKEN))
        assertEquals(TOKEN, store().get(key)?.reveal())
    }

    @Test
    fun aSecondPutReplacesTheFirst() {
        store().put(key, Secret("first"))
        store().put(key, Secret(TOKEN))
        assertEquals(TOKEN, store().get(key)?.reveal())
    }

    @Test
    fun keysAreIndependentAndAMissingKeyIsNull() {
        store().put(key, Secret(TOKEN))
        assertNull(store().get(other))
    }

    @Test
    fun deleteRemovesAndIsIdempotent() {
        store().put(key, Secret(TOKEN))
        store().delete(key)
        store().delete(key)
        assertNull(store().get(key))
    }

    @Test
    fun aRefreshTokenSizedSecretSurvives() {
        val long = "M.C5" + "x".repeat(1900)
        store().put(key, Secret(long))
        assertEquals(long, store().get(key)?.reveal())
    }

    protected companion object {
        const val TOKEN = "M.C5_BAY.refresh-canary-0123456789"
    }
}
