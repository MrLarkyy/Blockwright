package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Base64

/** How an API answer, or the lack of one, is shown to the model; the API's own body is never rewritten. */
object ToolResults {
    const val INVALID_ARGUMENTS = "invalid_arguments"
    const val API_UNREACHABLE = "api_unreachable"

    fun of(response: ApiResponse): CallToolResult {
        val mime = response.contentType?.substringBefore(';')?.trim()?.lowercase()
        val content = if (response.isSuccess && mime != null && mime.startsWith("image/")) {
            ImageContent(Base64.getEncoder().encodeToString(response.body), mime)
        } else {
            TextContent(response.text())
        }
        return CallToolResult(content = listOf(content), isError = !response.isSuccess)
    }

    fun invalidArguments(message: String): CallToolResult = failure(INVALID_ARGUMENTS, message)

    fun unreachable(cause: Exception): CallToolResult =
        failure(API_UNREACHABLE, "the API did not answer: ${cause.javaClass.simpleName}: ${cause.message}")

    private fun failure(code: String, message: String): CallToolResult {
        val body = buildJsonObject {
            put("error", buildJsonObject {
                put("code", code)
                put("message", message)
            })
        }
        return CallToolResult(content = listOf(TextContent(body.toString())), isError = true)
    }
}
