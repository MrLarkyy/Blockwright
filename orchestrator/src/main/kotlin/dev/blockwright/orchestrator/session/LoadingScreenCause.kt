package dev.blockwright.orchestrator.session

/** Why a client shows a loading screen, as `loading_screen` events name it. */
enum class LoadingScreenCause(val wire: String) {
    JOIN("join"),
    RECONNECT("reconnect"),
    RESPAWN("respawn"),
    DEATH_RESPAWN("death_respawn"),
    DIMENSION_CHANGE("dimension_change"),
}
