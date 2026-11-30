package dev.blockwright.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Replaces every local `$ref` in an OpenAPI fragment by its target, so a tool's schema stands alone. */
internal class RefResolver(private val document: JsonObject) {
    fun resolve(node: JsonElement, chain: List<String> = emptyList()): JsonElement = when (node) {
        is JsonObject -> resolveObject(node, chain)
        is JsonArray -> JsonArray(node.map { resolve(it, chain) })
        else -> node
    }

    fun resolveObject(node: JsonObject, chain: List<String> = emptyList()): JsonObject {
        val ref = (node[REF] as? JsonPrimitive)?.content ?: return JsonObject(node.mapValues { resolve(it.value, chain) })
        require(ref !in chain) { "the reference $ref is circular" }
        return resolveObject(lookup(ref), chain + ref)
    }

    private fun lookup(ref: String): JsonObject {
        require(ref.startsWith(LOCAL)) { "only local references are supported, not $ref" }
        var current: JsonElement = document
        for (segment in ref.removePrefix(LOCAL).split('/')) {
            current = requireNotNull((current as? JsonObject)?.get(unescape(segment))) { "the reference $ref does not resolve" }
        }
        return current.jsonObject
    }

    private fun unescape(segment: String) = segment.replace("~1", "/").replace("~0", "~")

    private companion object {
        const val REF = "\$ref"
        const val LOCAL = "#/"
    }
}
