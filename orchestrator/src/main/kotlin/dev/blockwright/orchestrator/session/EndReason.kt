package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.pool.ClientEnd

enum class EndReason(val wire: String) {
    RELEASED("released"),
    CLIENT_CRASHED("client_crashed"),
    CLIENT_STOPPED("client_stopped"),
    CLIENT_UNRESPONSIVE("client_unresponsive"),
    START_FAILED("start_failed"),
    ONLINE_MODE_REQUIRED("online_mode_required"),
    ACCOUNT_REJECTED("account_rejected"),
    ;

    companion object {
        fun of(kind: ClientEnd.Kind): EndReason = when (kind) {
            ClientEnd.Kind.RELEASED -> RELEASED
            ClientEnd.Kind.CRASHED -> CLIENT_CRASHED
            ClientEnd.Kind.STOPPED -> CLIENT_STOPPED
            ClientEnd.Kind.UNRESPONSIVE -> CLIENT_UNRESPONSIVE
            ClientEnd.Kind.START_FAILED -> START_FAILED
        }
    }
}
