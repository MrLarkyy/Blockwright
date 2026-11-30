package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** A model driving a session through the tools: the same script over every transport, one API request per call. */
class McpScenario(private val client: Client, private val stack: McpStack) {
    private fun text(result: CallToolResult): String = (result.content.single() as TextContent).text

    private fun json(result: CallToolResult): JsonObject = Json.parseToJsonElement(text(result)).jsonObject

    /** Calls the tool and checks it made exactly [apiRequests] requests to the API. */
    private suspend fun call(name: String, arguments: Map<String, Any?> = emptyMap(), apiRequests: Int = 1): CallToolResult {
        val before = stack.requests.size
        val result = client.callTool(name, arguments)
        assertEquals(apiRequests, stack.requests.size - before, "API requests made by $name: ${stack.requests.drop(before)}")
        return result
    }

    private suspend fun waitUntilReady(id: String) {
        val started = TimeSource.Monotonic.markNow()
        while (json(call("get_session", mapOf("sessionId" to id))).getValue("state").jsonPrimitive.content != "ready") {
            assertTrue(started.elapsedNow().inWholeSeconds < READY_SECONDS, "the session never became ready")
            delay(POLL.milliseconds)
        }
    }

    suspend fun run() {
        val before = stack.requests.size
        val tools = client.listTools().tools.map { it.name }.toSet()
        assertEquals(RealOpenApi.operations.map { it.toolName }.toSet(), tools)
        assertEquals(before, stack.requests.size, "listing tools must not touch the API")

        val created = call("create_session", mapOf("server" to mapOf("host" to "127.0.0.1", "port" to 25565), "username" to McpStack.PLAYER))
        assertFalse(created.isError == true, text(created))
        val id = json(created).getValue("id").jsonPrimitive.content
        stack.joinNextClient()
        waitUntilReady(id)

        assertFalse(call("send_chat", mapOf("sessionId" to id, "message" to "hello")).isError == true)
        val player = call("get_player_state", mapOf("sessionId" to id))
        assertEquals(McpStack.PLAYER, json(player).getValue("name").jsonPrimitive.content)
        assertTrue("session_ready" in text(call("list_events", mapOf("sessionId" to id))))
        assertFalse(call("list_events", mapOf("sessionId" to id, "after" to 1000)).isError == true)

        val refused = call("get_session", mapOf("sessionId" to id, "bogus" to 1), apiRequests = 0)
        assertEquals(true, refused.isError)
        assertTrue("invalid_arguments" in text(refused))

        val missing = call("get_session", mapOf("sessionId" to "nope"))
        assertEquals(true, missing.isError)
        assertTrue("not_found" in text(missing), text(missing))

        assertFalse(call("end_session", mapOf("sessionId" to id)).isError == true)
        val ended = call("move_to", mapOf("sessionId" to id, "x" to 1, "y" to 64, "z" to 1))
        assertEquals(true, ended.isError)
        assertTrue("session_ended" in text(ended), text(ended))
    }

    private companion object {
        const val READY_SECONDS = 10
        const val POLL = 50
    }
}
