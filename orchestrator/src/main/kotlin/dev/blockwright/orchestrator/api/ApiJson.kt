package dev.blockwright.orchestrator.api

import kotlinx.serialization.json.Json

/** The one JSON setting of the API: strict on input (unknown keys are a 400), absent instead of null on output. */
object ApiJson {
    val format = Json {
        explicitNulls = false
        encodeDefaults = false
    }
}
