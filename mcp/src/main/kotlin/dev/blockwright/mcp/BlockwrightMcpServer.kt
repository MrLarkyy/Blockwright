package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.IOException

/**
 * The MCP face of the HTTP API: a tool per API operation, each call exactly one API request. It holds no state besides
 * the immutable tool list, so concurrent calls go to the API concurrently and the API's own answer (busy included)
 * reaches the model as it is.
 */
class BlockwrightMcpServer(private val api: ApiClient, private val operations: List<ApiOperation>) {
    /** A server with every tool registered; safe to share between sessions. */
    fun build(): Server {
        val capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))
        return Server(Implementation(name = NAME, version = VERSION), ServerOptions(capabilities)).also { server ->
            operations.forEach { operation ->
                val tool = Tool(name = operation.toolName, inputSchema = operation.inputSchema, description = operation.description)
                server.addTool(tool) { request -> invoke(operation, request.arguments) }
            }
        }
    }

    private suspend fun invoke(operation: ApiOperation, arguments: JsonObject?): CallToolResult = try {
        ToolResults.of(api.call(operation, ToolInput.parse(operation, arguments)))
    } catch (e: InvalidArgumentsException) {
        ToolResults.invalidArguments(e.message.orEmpty())
    } catch (e: IOException) {
        ToolResults.unreachable(e)
    }

    companion object {
        const val NAME = "blockwright"
        const val VERSION = "0.1.0"

        /** Reads the API's OpenAPI document and builds the tools from it; fails when the API cannot be reached or is not v0. */
        suspend fun connect(api: ApiClient): BlockwrightMcpServer {
            val response = api.openApi()
            check(response.isSuccess) { "the API answered ${response.status} for its OpenAPI document" }
            return BlockwrightMcpServer(api, OpenApiOperations.parse(Json.parseToJsonElement(response.text()).jsonObject))
        }
    }
}
