package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger

/** Classifies the raw level-loading facts of the agent; the policy on which causes matter lives with the consumers. */
object LoadingScreens {
    /** [firstLoginSeen] is true when the session already saw a login before this event (only read for a login). */
    fun cause(event: LevelLoading, firstLoginSeen: Boolean): LoadingScreenCause = when (event.trigger) {
        LevelTrigger.LOGIN -> if (firstLoginSeen) LoadingScreenCause.RECONNECT else LoadingScreenCause.JOIN
        LevelTrigger.RESPAWN -> when {
            event.previousDimension != null && event.previousDimension != event.dimension -> LoadingScreenCause.DIMENSION_CHANGE
            event.dead -> LoadingScreenCause.DEATH_RESPAWN
            else -> LoadingScreenCause.RESPAWN
        }
    }
}
