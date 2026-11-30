package dev.blockwright.orchestrator.pool

/**
 * Why a pooled client ended; [detail] may carry text the server or client chose, so a consumer cuts it before showing it.
 * [key] is the translation key of a refusal before the join, when there was one.
 */
data class ClientEnd(val kind: Kind, val detail: String? = null, val key: String? = null) {
    enum class Kind { RELEASED, CRASHED, STOPPED, UNRESPONSIVE, START_FAILED }

    companion object {
        /** The [key] of a start that failed because the Microsoft account could not be used. */
        const val ACCOUNT_REJECTED_KEY = "blockwright.account_rejected"
    }
}
