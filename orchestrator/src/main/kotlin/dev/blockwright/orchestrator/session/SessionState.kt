package dev.blockwright.orchestrator.session

enum class SessionState(val wire: String) {
    STARTING("starting"),
    READY("ready"),
    ENDED("ended"),
}
