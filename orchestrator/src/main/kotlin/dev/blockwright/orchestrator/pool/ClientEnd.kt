package dev.blockwright.orchestrator.pool

/** Why a pooled client ended; [detail] may carry text the server or client chose, so a consumer cuts it before showing it. */
data class ClientEnd(val kind: Kind, val detail: String? = null) {
    enum class Kind { RELEASED, CRASHED, STOPPED, UNRESPONSIVE, START_FAILED }
}
