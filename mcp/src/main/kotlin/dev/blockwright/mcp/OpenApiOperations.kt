package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The tools of an API: one per operation of its OpenAPI document except the document itself and the WebSocket
 * stream. Path and query parameters and the properties of the JSON body become the arguments of one flat schema.
 */
object OpenApiOperations {
    private const val OPEN_API_DOCUMENT = "getOpenApi"
    private const val UPGRADE_STATUS = "101"
    private const val JSON = "application/json"
    private const val DEEP_OBJECT = "deepObject"
    private val METHODS = setOf("get", "post", "put", "patch", "delete")

    fun parse(document: JsonObject): List<ApiOperation> {
        val refs = RefResolver(document)
        val operations = document.getValue("paths").jsonObject.flatMap { (path, item) ->
            val shared: List<JsonElement> = item.jsonObject["parameters"]?.jsonArray.orEmpty()
            item.jsonObject.filterKeys { it in METHODS }.mapNotNull { (method, op) -> operation(refs, path, method, op.jsonObject, shared) }
        }
        val clashes = operations.groupBy { it.toolName }.filterValues { it.size > 1 }.keys
        require(clashes.isEmpty()) { "two operations map to the tool names $clashes" }
        return operations
    }

    private fun operation(refs: RefResolver, path: String, method: String, op: JsonObject, shared: List<JsonElement>): ApiOperation? {
        val id = requireNotNull(op["operationId"]?.jsonPrimitive?.content) { "$method $path has no operationId" }
        if (id == OPEN_API_DOCUMENT || UPGRADE_STATUS in op["responses"]?.jsonObject.orEmpty()) return null
        val schema = ArgumentSchema(id)
        val pathParams = linkedSetOf<String>()
        val queryParams = linkedSetOf<String>()
        val deepObjects = linkedMapOf<String, Set<String>>()
        for (raw in shared + op["parameters"]?.jsonArray.orEmpty()) {
            val parameter = refs.resolveObject(raw.jsonObject)
            val name = parameter.getValue("name").jsonPrimitive.content
            when (val location = parameter.getValue("in").jsonPrimitive.content) {
                "path" -> pathParams += name
                "query" -> queryParams += name
                else -> throw IllegalArgumentException("$id: a $location parameter is not supported")
            }
            val argument = parameterSchema(refs, parameter)
            if (parameter["style"]?.jsonPrimitive?.content == DEEP_OBJECT) {
                deepObjects[name] = argument["properties"]?.jsonObject.orEmpty().keys
            }
            schema.add(name, argument, parameter["required"]?.jsonPrimitive?.boolean == true)
        }
        val bodyParams = op["requestBody"]?.let { body -> bodyProperties(refs, id, refs.resolveObject(body.jsonObject), schema) }
        return ApiOperation(
            operationId = id,
            toolName = ToolNames.fromOperationId(id),
            description = listOfNotNull(op["summary"], op["description"]).joinToString("\n\n") { it.jsonPrimitive.content },
            method = method.uppercase(),
            pathTemplate = path,
            pathParams = pathParams,
            queryParams = queryParams,
            deepObjectParams = deepObjects,
            bodyParams = bodyParams.orEmpty(),
            hasBody = bodyParams != null,
            inputSchema = schema.build(),
        )
    }

    private fun parameterSchema(refs: RefResolver, parameter: JsonObject): JsonObject {
        val schema = refs.resolveObject(parameter.getValue("schema").jsonObject)
        val description = parameter["description"] ?: return schema
        return JsonObject(schema + ("description" to description))
    }

    private fun bodyProperties(refs: RefResolver, id: String, body: JsonObject, into: ArgumentSchema): Set<String> {
        val content = requireNotNull(body["content"]?.jsonObject?.get(JSON)) { "$id: only a $JSON body is supported" }
        val schema = refs.resolveObject(content.jsonObject.getValue("schema").jsonObject)
        require(schema["type"]?.jsonPrimitive?.content == "object") { "$id: the body must be an object" }
        val required = schema["required"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet()
        val properties = schema["properties"]?.jsonObject.orEmpty()
        properties.forEach { (name, property) -> into.add(name, property, name in required) }
        return properties.keys
    }

    private class ArgumentSchema(private val operationId: String) {
        private val properties = LinkedHashMap<String, JsonElement>()
        private val required = mutableListOf<String>()

        fun add(name: String, schema: JsonElement, isRequired: Boolean) {
            require(properties.put(name, schema) == null) { "$operationId: the argument '$name' is declared twice" }
            if (isRequired) required += name
        }

        fun build() = ToolSchema(properties = JsonObject(properties), required = required.ifEmpty { null })
    }
}
