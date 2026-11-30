package dev.blockwright.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The API's OpenAPI document as shipped in the orchestrator, and the tools built from it. */
object RealOpenApi {
    val document: JsonObject by lazy {
        val stream = checkNotNull(RealOpenApi::class.java.getResourceAsStream("/openapi/blockwright-v0.json")) { "the OpenAPI resource is missing" }
        Json.parseToJsonElement(stream.use { String(it.readBytes(), Charsets.UTF_8) }).jsonObject
    }

    val operations: List<ApiOperation> by lazy { OpenApiOperations.parse(document) }

    fun operation(toolName: String): ApiOperation = operations.single { it.toolName == toolName }
}
