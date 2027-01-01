package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/**
 * One image of a run. [file] is relative to the artefact directory and always uses `/`. [complete] is false when the
 * frame was taken before everything in view had been drawn.
 */
@Serializable
data class ScenarioImage(
    val step: Int,
    val name: String,
    val file: String,
    val width: Int,
    val height: Int,
    val complete: Boolean,
    val client: String? = null,
)
