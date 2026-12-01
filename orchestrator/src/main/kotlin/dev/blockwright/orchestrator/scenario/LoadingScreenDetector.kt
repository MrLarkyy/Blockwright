package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.orchestrator.session.LoadingScreenCause

/** Flags a loading screen the player did not ask for: after a reconnect or a plain respawn; joins, dimension changes and death respawns are normal. */
class LoadingScreenDetector : Detector {
    override val name = NAME

    override fun observe(event: ApiEvent): Finding? {
        if (event.type != ApiEventType.LOADING_SCREEN || event.cause !in FLAGGED) return null
        return Finding(NAME, event.cause.orEmpty(), event.dimension, event.previousDimension, event.seq)
    }

    companion object {
        const val NAME = "loading_screen"
        private val FLAGGED = setOf(LoadingScreenCause.RECONNECT.wire, LoadingScreenCause.RESPAWN.wire)
    }
}
