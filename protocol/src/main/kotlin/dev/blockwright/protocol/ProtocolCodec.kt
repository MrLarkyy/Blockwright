package dev.blockwright.protocol

import dev.blockwright.protocol.message.ControlMessage
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** One JSON object per text frame, discriminated by `type`; strict: an unknown field, a missing field or a wrong type is malformed. */
object ProtocolCodec {
    const val MAX_FRAME_BYTES = 64 * 1024
    private const val DISCRIMINATOR = "type"
    private const val REASON_LIMIT = 200

    private val json = Json {
        classDiscriminator = DISCRIMINATOR
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
    }

    private val knownTypes: Set<String> =
        ControlMessage.serializer().descriptor.getElementDescriptor(1).elementNames.toSet()

    fun encode(message: ControlMessage): String = json.encodeToString(ControlMessage.serializer(), message)

    fun decode(text: String): Decoded {
        val tree = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            return Decoded.Malformed(reason(e), null)
        }
        val obj = tree as? JsonObject ?: return Decoded.Malformed("frame is not a JSON object", null)
        val id = (obj["id"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
        val type = (obj[DISCRIMINATOR] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return Decoded.Malformed("missing string field $DISCRIMINATOR", id)
        if (type !in knownTypes) return Decoded.Unknown(type.take(REASON_LIMIT), id)
        return try {
            Decoded.Message(json.decodeFromJsonElement(ControlMessage.serializer(), obj))
        } catch (e: SerializationException) {
            Decoded.Malformed(reason(e), id)
        } catch (e: IllegalArgumentException) {
            Decoded.Invalid(reason(e), id)
        }
    }

    private fun reason(e: Exception): String = (e.message ?: e.javaClass.simpleName).lineSequence().first().take(REASON_LIMIT)
}
