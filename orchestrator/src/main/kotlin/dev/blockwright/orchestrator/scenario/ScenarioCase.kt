package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.json.JsonPrimitive

/** One thing to run from a file: the file itself, or it with one row of its `parameters` filled in. [row] counts from 1. */
data class ScenarioCase(
    val scenario: Scenario,
    val row: Int? = null,
    val values: Map<String, JsonPrimitive> = emptyMap(),
) {
    /** `name`, or `name[2: mode=creative]` for a row; long values are cut. */
    val title: String
        get() = if (row == null) {
            scenario.name
        } else {
            "${scenario.name}[$row: ${values.entries.joinToString { "${it.key}=${it.value.content.take(TITLE_VALUE_CHARS)}" }}]"
        }

    private companion object {
        const val TITLE_VALUE_CHARS = 40
    }
}
