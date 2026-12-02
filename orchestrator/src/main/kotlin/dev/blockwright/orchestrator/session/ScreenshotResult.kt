package dev.blockwright.orchestrator.session

/** A screenshot, or the agent's failure or silence ([Refused] is never a reply) for the caller to map. */
sealed interface ScreenshotResult {
    data class Taken(val image: ScreenshotImage) : ScreenshotResult

    data class Refused(val outcome: AgentOutcome) : ScreenshotResult
}
