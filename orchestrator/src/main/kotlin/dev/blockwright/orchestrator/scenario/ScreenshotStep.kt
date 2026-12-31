package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Writes what the client renders to the run's artefacts as `images/<name>.png`. Needs the `snapshot` profile. */
@Serializable
@SerialName("screenshot")
data class ScreenshotStep(val name: String, val width: Int? = null, val height: Int? = null) : ScenarioStep {
    override val kind get() = "screenshot"
}
