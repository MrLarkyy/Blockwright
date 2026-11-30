package dev.blockwright.orchestrator.api

import kotlinx.serialization.json.jsonObject

/** The shipped OpenAPI document as the tests read it. */
object OpenApiResource {
    class Operation(val method: String, val path: String, val id: String)

    val text: String = checkNotNull(OpenApiResource::class.java.getResource("/openapi/blockwright-v0.json")).readText()

    val root = text.json()

    private val methods = setOf("get", "put", "post", "delete", "patch", "head", "options")

    fun operations(): List<Operation> = root["paths"]!!.jsonObject.flatMap { (path, item) ->
        item.jsonObject.filterKeys { it in methods }.map { (method, op) ->
            Operation(method.uppercase(), path, op.jsonObject["operationId"].toString().trim('"'))
        }
    }
}
