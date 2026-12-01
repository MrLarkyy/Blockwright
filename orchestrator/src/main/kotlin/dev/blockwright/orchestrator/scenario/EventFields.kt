package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType

/** The event type names and string fields a `wait_for` step can match. */
object EventFields {
    fun wire(type: ApiEventType): String = ApiEventType.serializer().descriptor.getElementName(type.ordinal)

    fun value(event: ApiEvent, field: String): String? = when (field) {
        "reason" -> event.reason
        "detail" -> event.detail
        "player" -> event.player
        "screen" -> event.screen
        "message" -> event.message
        "key" -> event.key
        "pack" -> event.pack
        "url" -> event.url
        "hash" -> event.hash
        "status" -> event.status
        "prompt" -> event.prompt
        "cause" -> event.cause
        "dimension" -> event.dimension
        "previousDimension" -> event.previousDimension
        else -> null
    }

    fun matches(event: ApiEvent, type: String, where: Map<String, String>): Boolean =
        wire(event.type) == type && where.all { (field, expected) -> value(event, field) == expected }
}
