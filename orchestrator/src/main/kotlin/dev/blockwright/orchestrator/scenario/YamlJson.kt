package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Turns what the YAML reader built into a [JsonElement]; anything that is not a string-keyed map, list or plain scalar is refused. */
object YamlJson {
    const val MAX_NODES = 20_000

    fun convert(value: Any?): JsonElement = Walk().element(value, "")

    private class Walk {
        private var nodes = 0

        fun element(value: Any?, path: String): JsonElement {
            if (++nodes > MAX_NODES) throw ScenarioInvalidException(path.ifEmpty { "/" }, "more than $MAX_NODES values")
            return when (value) {
                null -> JsonNull
                is String -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                is Int -> JsonPrimitive(value)
                is Long -> JsonPrimitive(value)
                is Double -> number(value, path)
                is Map<*, *> -> JsonObject(value.entries.associate { (key, child) ->
                    if (key !is String) throw ScenarioInvalidException(path.ifEmpty { "/" }, "keys must be text, found ${key?.javaClass?.simpleName ?: "null"}")
                    key to element(child, "$path/${escape(key)}")
                })
                is List<*> -> JsonArray(value.mapIndexed { index, child -> element(child, "$path/$index") })
                else -> throw ScenarioInvalidException(path.ifEmpty { "/" }, "unsupported value of type ${value.javaClass.simpleName}")
            }
        }

        private fun number(value: Double, path: String): JsonElement {
            if (!value.isFinite()) throw ScenarioInvalidException(path.ifEmpty { "/" }, "numbers must be finite")
            val whole = value.toLong()
            return if (whole.toDouble() == value && kotlin.math.abs(value) < MAX_EXACT) JsonPrimitive(whole) else JsonPrimitive(value)
        }

        private fun escape(key: String) = key.replace("~", "~0").replace("/", "~1")
    }

    private const val MAX_EXACT = 9.0e15
}
