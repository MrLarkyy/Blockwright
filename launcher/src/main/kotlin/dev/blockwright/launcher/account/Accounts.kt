package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.OnlineAccess
import dev.blockwright.launcher.launch.Secret
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The user's Microsoft accounts: sign in once with a device code, then hand a fresh access token to each client.
 * The refresh token lives only in the OS secret store, the access token only in memory until shortly before it
 * expires. [store] is lazy so that a missing secret store fails only what needs it.
 */
class Accounts(
    private val index: AccountIndex,
    private val store: Lazy<SecretStore>,
    private val msa: DeviceCodeLogin,
    private val minecraft: MinecraftAuth,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : AccountSource {
    private class Cached(val token: Secret, val usableUntilMillis: Long)

    private val cache = ConcurrentHashMap<UUID, Cached>()
    private val locks = ConcurrentHashMap<UUID, Any>()

    fun login(clientId: String, prompt: (DeviceCodePrompt) -> Unit): AccountRecord {
        val secrets = store.value
        val tokens = msa.login(clientId, prompt)
        val refresh = tokens.refresh ?: throw AccountException("Microsoft did not grant a lasting sign-in; check the app's offline_access permission")
        val session = minecraft.authenticate(tokens.access)
        val key = SecretStore.refreshTokenKey(session.uuid)
        secrets.put(key, refresh)
        val record = AccountRecord(session.uuid.toString(), session.name, clientId)
        try {
            index.put(record)
        } catch (e: AccountException) {
            secrets.delete(key)
            throw e
        }
        remember(session)
        return record
    }

    override fun list(): List<AccountRecord> = index.list()

    /** [ref] is a profile name (any case) or a UUID. */
    fun remove(ref: String) {
        val record = find(ref)
        val uuid = UUID.fromString(record.uuid)
        synchronized(lockOf(uuid)) {
            store.value.delete(SecretStore.refreshTokenKey(uuid))
            index.remove(record.uuid)
            cache.remove(uuid)
        }
    }

    override fun access(ref: String): OnlineAccess {
        val record = find(ref)
        val uuid = UUID.fromString(record.uuid)
        synchronized(lockOf(uuid)) {
            val cached = cache[uuid]?.takeIf { nowMillis() < it.usableUntilMillis }
            return OnlineAccess(uuid, cached?.token ?: renew(record, uuid))
        }
    }

    private fun renew(record: AccountRecord, uuid: UUID): Secret {
        val key = SecretStore.refreshTokenKey(uuid)
        val stored = store.value.get(key) ?: throw AccountException("no stored sign-in for ${record.name}; run `blockwright account login`")
        val tokens = msa.refresh(record.clientId, stored)
        // The service may invalidate the old refresh token when it rotates: keep the new one before anything else can fail.
        tokens.refresh?.let { store.value.put(key, it) }
        val session = minecraft.authenticate(tokens.access)
        if (session.uuid != uuid) throw AccountException("the signed-in profile of ${record.name} changed; sign in again")
        if (session.name != record.name) index.put(record.copy(name = session.name))
        return remember(session)
    }

    private fun remember(session: MinecraftSession): Secret {
        val usable = nowMillis() + session.expiresInSeconds * MILLIS - EXPIRY_MARGIN_MILLIS
        cache[session.uuid] = Cached(session.accessToken, usable)
        return session.accessToken
    }

    private fun lockOf(uuid: UUID): Any = locks.computeIfAbsent(uuid) { Any() }

    private fun find(ref: String): AccountRecord {
        val wanted = ref.trim()
        val matches = index.list().filter { it.name.equals(wanted, ignoreCase = true) || sameUuid(it.uuid, wanted) }
        return matches.singleOrNull()
            ?: throw AccountException(if (matches.isEmpty()) "no account '${shown(wanted)}'; see `blockwright account list`" else "'${shown(wanted)}' matches several accounts; use the UUID")
    }

    private fun sameUuid(uuid: String, ref: String): Boolean = uuid.replace("-", "").equals(ref.replace("-", ""), ignoreCase = true)

    private fun shown(ref: String): String = ref.filterNot { it.isISOControl() }.take(MAX_SHOWN)

    companion object {
        private const val MILLIS = 1000L
        private const val EXPIRY_MARGIN_MILLIS = 5 * 60 * 1000L
        private const val MAX_SHOWN = 40

        /** The accounts of this user: the per-OS config directory and the OS secret store, resolved on first use. */
        fun forUser(): Accounts {
            val http = AuthHttp()
            return Accounts(
                AccountIndex(AccountIndex.userFile()),
                lazy { SecretStores.forPlatform() },
                DeviceCodeLogin(http),
                MinecraftAuth(http),
            )
        }
    }
}
