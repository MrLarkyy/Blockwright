package dev.blockwright.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/** The API request a tool call stands for: the path with its parameters filled in, the query string and the JSON body. */
class ToolInput private constructor(val path: String, val query: String, val body: String?) {
    /** Path and query as sent to the API. */
    val target: String get() = if (query.isEmpty()) path else "$path?$query"

    companion object {
        private val DOT_SEGMENTS = setOf(".", "..")

        /** Sorts [arguments] into path, query and body; an unknown or malformed argument fails before any request. */
        fun parse(operation: ApiOperation, arguments: JsonObject?): ToolInput {
            val given = arguments.orEmpty()
            val unknown = given.keys - operation.argumentNames
            if (unknown.isNotEmpty()) throw InvalidArgumentsException("unknown arguments: ${unknown.sorted().joinToString()}")
            var path = operation.pathTemplate
            for (name in operation.pathParams) {
                path = path.replace("{$name}", encode(segment(name, given[name])))
            }
            val query = operation.queryParams.mapNotNull { name -> present(given[name])?.let { "${encode(name)}=${encode(scalar(name, it))}" } }
            val body = if (operation.hasBody) Json.encodeToString(JsonObject(given.filterKeys { it in operation.bodyParams })) else null
            return ToolInput(path, query.joinToString("&"), body)
        }

        private fun segment(name: String, value: JsonElement?): String {
            val text = scalar(name, present(value) ?: throw InvalidArgumentsException("the argument '$name' is required"))
            if (text in DOT_SEGMENTS || text.isEmpty()) throw InvalidArgumentsException("the argument '$name' is not a valid path segment")
            return text
        }

        private fun present(value: JsonElement?): JsonElement? = value?.takeUnless { it is JsonNull }

        private fun scalar(name: String, value: JsonElement): String =
            (value as? JsonPrimitive)?.content ?: throw InvalidArgumentsException("the argument '$name' must be a string, number or boolean")

        private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
    }
}
