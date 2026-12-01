package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.ClientPool
import dev.blockwright.orchestrator.pool.ClientSpawner
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.Identities
import dev.blockwright.orchestrator.session.SessionService
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.runBlocking
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The HTTP API on its own port, with the pool and sessions behind it. It listens as [config] says once built. [close]
 * stops the HTTP side first, then runs [beforePoolClose] (to cut work a pooled client's start is still waiting on), then
 * every pooled client, then the control [endpoint] and finally [onClose]
 * (the caller's own resources, e.g. a download transport); each step runs even when an earlier one fails.
 */
class ApiServer(
    private val config: ApiConfig,
    spawner: ClientSpawner,
    private val endpoint: AgentEndpoint,
    poolConfig: PoolConfig = PoolConfig(),
    requestTimeout: Duration = 10.seconds,
    private val beforePoolClose: () -> Unit = {},
    private val onClose: () -> Unit = {},
    accounts: AccountSource? = null,
) : AutoCloseable {
    /** The events of every session; with [sessions] this is what an in-process caller (the scenario runner) drives. */
    val events = EventBus()
    private val pool = ClientPool(spawner, poolConfig)
    val sessions = SessionService(pool, events, requestTimeout, Identities(accounts))
    private val server = embeddedServer(CIO, port = config.port, host = config.host) {
        blockwrightApi(sessions, events, config.token, config.maxBodyBytes)
    }

    init {
        try {
            server.start(wait = false)
        } catch (e: Throwable) {
            closeQuietly(e)
            throw e
        }
    }

    /** The port the API listens on, also when [ApiConfig.port] was 0. */
    val port: Int = runBlocking { server.engine.resolvedConnectors().first().port }

    val host: String get() = config.host

    val token: ApiToken get() = config.token

    override fun close() {
        try {
            server.stop(GRACE_MILLIS, TIMEOUT_MILLIS)
        } finally {
            closeSessions()
        }
    }

    private fun closeSessions() {
        try {
            beforePoolClose()
        } finally {
            try {
                sessions.close()
            } finally {
                try {
                    pool.close()
                } finally {
                    try {
                        endpoint.close()
                    } finally {
                        onClose()
                    }
                }
            }
        }
    }

    private fun closeQuietly(cause: Throwable) {
        try {
            close()
        } catch (e: Exception) {
            cause.addSuppressed(e)
        }
    }

    private companion object {
        const val GRACE_MILLIS = 100L
        const val TIMEOUT_MILLIS = 1000L
    }
}
