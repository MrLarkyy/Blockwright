package dev.blockwright.orchestrator.session

import dev.blockwright.launcher.account.AccountException
import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.launcher.launch.LaunchException
import dev.blockwright.launcher.launch.OfflineUuid
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hands out the identity of each session and keeps the names of live sessions apart: a name is taken per server
 * until its [Reservation] is released. Pools count up (`bot1`, `bot2`, ...) and never reuse a number, so names stay
 * distinct for the lifetime of this object and are the same on a fresh one. [accounts] backs `microsoft` identities.
 */
class Identities(private val accounts: AccountSource? = null) {
    private val lock = Any()
    private val live = HashSet<String>()
    private val counters = HashMap<String, Int>()

    /** An identity held on one server; [release] gives the name back, once. */
    class Reservation internal constructor(val identity: SessionIdentity, private val onRelease: () -> Unit) {
        private val released = AtomicBoolean()

        fun release() {
            if (released.compareAndSet(false, true)) onRelease()
        }
    }

    /** Throws [IllegalArgumentException] for an invalid or unknown identity and [SessionException.IdentityInUse] for a taken name. */
    fun reserve(host: String, port: Int, request: IdentityRequest): Reservation {
        val server = "${host.lowercase()}:$port"
        return when (request) {
            is IdentityRequest.OfflineName -> fixed(server, offline(request.name))
            is IdentityRequest.OfflinePool -> pooled(server, request.pool)
            is IdentityRequest.MicrosoftAccount -> fixed(server, microsoft(request.account))
        }
    }

    private fun fixed(server: String, identity: SessionIdentity): Reservation = synchronized(lock) {
        if (!live.add(key(server, identity.name))) throw SessionException.IdentityInUse("the name '${identity.name}' is already in use on this server")
        reservation(server, identity)
    }

    private fun pooled(server: String, pool: String): Reservation {
        require(POOL.matches(pool)) { "pool must be 1-$MAX_POOL_PREFIX letters, digits or underscores" }
        synchronized(lock) {
            val counter = pool.lowercase()
            while (true) {
                val number = (counters[counter] ?: 0) + 1
                counters[counter] = number
                val name = pool + number
                if (name.length > MAX_NAME) throw SessionException.IdentityInUse("the pool '$pool' has no free name left")
                if (live.add(key(server, name))) return reservation(server, SessionIdentity(IdentityType.OFFLINE, name, OfflineUuid.of(name), pool = pool))
            }
        }
    }

    private fun offline(name: String): SessionIdentity {
        try {
            OfflineUuid.validate(name)
        } catch (e: LaunchException) {
            throw IllegalArgumentException(e.message, e)
        }
        return SessionIdentity(IdentityType.OFFLINE, name, OfflineUuid.of(name))
    }

    private fun microsoft(ref: String): SessionIdentity {
        val source = requireNotNull(accounts) { "no Microsoft account is available" }
        val records = try {
            source.list()
        } catch (e: AccountException) {
            throw IllegalArgumentException(e.message, e)
        }
        val wanted = ref.trim()
        val record = records.singleOrNull { it.name.equals(wanted, ignoreCase = true) || it.uuid.replace("-", "").equals(wanted.replace("-", ""), ignoreCase = true) }
            ?: throw IllegalArgumentException("no stored account matches that name or UUID; see `blockwright account list`")
        return SessionIdentity(IdentityType.MICROSOFT, record.name, UUID.fromString(record.uuid), account = record.name)
    }

    private fun reservation(server: String, identity: SessionIdentity) =
        Reservation(identity) { synchronized(lock) { live.remove(key(server, identity.name)) } }

    private fun key(server: String, name: String) = "$server/${name.lowercase()}"

    private companion object {
        const val MAX_NAME = 16
        const val MAX_POOL_PREFIX = 12
        val POOL = Regex("[A-Za-z0-9_]{1,$MAX_POOL_PREFIX}")
    }
}
