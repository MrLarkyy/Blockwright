package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.serverrunner.NetworkBackend
import dev.blockwright.serverrunner.NetworkRunConfig
import dev.blockwright.serverrunner.ProxyRunConfig
import dev.blockwright.serverrunner.ServerNetwork
import dev.blockwright.serverrunner.ServerRunConfig
import dev.blockwright.serverrunner.VelocityNetworkRunner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.TimeSource

/**
 * A real client joins a real Velocity proxy and switches between its two Paper backends and back. Runs only in
 * `integrationTest` with the user's `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class VelocityNetworkIntegrationTest {
    private val artefacts = RealClients.artefacts.resolve("velocity-network")

    private fun backend(name: String) = NetworkBackend(
        name,
        ServerRunConfig(
            version = RealClients.VERSION,
            build = RealClients.PAPER_BUILD,
            cacheRoot = RealClients.cacheRoot,
            artifactDir = artefacts.resolve(name),
            acceptEula = true,
            propertyOverrides = RealClients.serverProperties,
        ),
    )

    private fun startNetwork(): ServerNetwork = VelocityNetworkRunner().start(
        NetworkRunConfig(
            ProxyRunConfig("4.4.1", 1, cacheRoot = RealClients.cacheRoot, artifactDir = artefacts.resolve("proxy")),
            listOf(backend("first"), backend("second")),
        ),
    )

    private fun eventually(what: String, probe: () -> Boolean) {
        val started = TimeSource.Monotonic.markNow()
        while (!probe()) {
            check(started.elapsedNow() < RealClients.JOIN_TIMEOUT) { "timed out waiting for $what" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun IntegrationApi.reconnects(id: String): Int =
        events(id).count { it.str("type") == "loading_screen" && it.str("cause") == "reconnect" }

    private fun IntegrationApi.switchTo(id: String, backend: String) {
        // No feedback window: the client leaves this server's play phase while the command runs.
        val sent = call("POST", "/v0/sessions/$id/actions/command", """{"command":"server $backend","feedbackTicks":0}""")
        assertEquals(200, sent.statusCode(), sent.body())
    }

    @Test
    fun aClientJoinsThroughTheProxyAndSwitchesBetweenTwoBackends() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        startNetwork().use { network ->
            val first = CopyOnWriteArrayList<String>()
            val second = CopyOnWriteArrayList<String>()
            network.backend("first").onLine { first += it }
            network.backend("second").onLine { second += it }
            val joined = "$USER joined the game"
            val left = "$USER left the game"
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, artefacts.resolve("clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val api = IntegrationApi(server)
                val id = checkNotNull(api.create("""{"server":{"host":"127.0.0.1","port":${network.port}},"username":"$USER"}""").str("id"))
                api.awaitReady(id)
                eventually("the join on the first backend") { first.any { joined in it } }

                api.switchTo(id, "second")
                eventually("the join on the second backend") { second.any { joined in it } }
                eventually("the leave on the first backend") { first.any { left in it } }
                eventually("a reconnect loading screen") { api.reconnects(id) == 1 }
                api.awaitReady(id)

                api.switchTo(id, "first")
                eventually("the second join on the first backend") { first.count { joined in it } == 2 }
                eventually("the leave on the second backend") { second.any { left in it } }
                eventually("the second reconnect loading screen") { api.reconnects(id) == 2 }
                api.awaitReady(id)

                assertEquals(202, api.call("DELETE", "/v0/sessions/$id").statusCode())
            }
        }
    }

    private companion object {
        const val USER = "bw_network"
        const val POLL_MILLIS = 500L
    }
}
