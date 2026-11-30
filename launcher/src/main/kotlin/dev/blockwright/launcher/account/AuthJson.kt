package dev.blockwright.launcher.account

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Reads response fields without ever putting a response value into an error. */
object AuthJson {
    private val ERROR_CODE = Regex("[A-Za-z0-9_.]{1,64}")

    fun string(obj: JsonObject, name: String): String? = (obj[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun long(obj: JsonObject, name: String): Long? = (obj[name] as? JsonPrimitive)?.longOrNull

    fun obj(obj: JsonObject, name: String): JsonObject? = obj[name] as? JsonObject

    fun array(obj: JsonObject, name: String): List<JsonElement> = (obj[name] as? JsonArray).orEmpty()

    /** The `error` code of an OAuth answer, only when it is a plain code; anything else is not shown. */
    fun errorCode(obj: JsonObject): String? = string(obj, "error")?.takeIf { ERROR_CODE.matches(it) }

    fun required(obj: JsonObject, name: String, what: String): String =
        string(obj, name)?.takeIf { it.isNotEmpty() } ?: throw AccountException("$what answered without $name")
}
