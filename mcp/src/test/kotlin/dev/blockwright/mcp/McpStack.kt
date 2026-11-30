package dev.blockwright.mcp

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.PlayerState
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.runBlocking
import java.net.URI

/**
 * The real API over fake clients, a counting proxy in front of it and the adapter on the proxy: what an MCP client
 * reaches, with every API request visible. [close] stops each piece, the fake agents included.
 */
class McpStack : AutoCloseable {
    private val endpoint = AgentEndpoint()
    private val spawner = FakeClientSpawner(endpoint)
    private val api = ApiServer(ApiConfig(), spawner, endpoint)
    private val proxy = CountingApiProxy(api.port)
    private val client = ApiClient(URI(proxy.url), api.token.reveal())
    private val adapter = runBlocking { BlockwrightMcpServer.connect(client) }

    val requests: List<String> get() = proxy.requests

    fun newServer(): Server = adapter.build()

    /** Takes the client the API spawned for the session just created, lets it join and answers every request it gets. */
    fun joinNextClient(player: String = PLAYER) {
        val agent = spawner.next().connect()
        agent.send(Joined(player))
        Thread { answerForever(agent, player) }.also { it.isDaemon = true }.start()
    }

    private fun answerForever(agent: TestAgentClient, player: String) {
        try {
            while (!agent.closed.isDone) {
                val request = nextOrNull(agent) as? AgentRequest ?: continue
                agent.send(if (request is GetPlayerState) state(request.id, player) else Done(request.id))
            }
        } catch (_: Exception) {
            // the connection ended with the test
        }
    }

    private fun nextOrNull(agent: TestAgentClient) = try {
        agent.next()
    } catch (_: IllegalStateException) {
        null
    }

    private fun state(id: Long, player: String) =
        PlayerState(id, player, "u-1", 1.5, 64.0, -2.0, 90.0, 10.0, 0.0, -0.1, 0.0, true, 20.0, 18, "survival", "minecraft:overworld")

    override fun close() {
        try {
            client.close()
            proxy.close()
        } finally {
            spawner.disconnectAgents()
            api.close()
        }
    }

    companion object {
        const val PLAYER = "bot_1"
    }
}
