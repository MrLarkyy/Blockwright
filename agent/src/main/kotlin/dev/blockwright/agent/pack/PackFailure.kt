package dev.blockwright.agent.pack

/** The reasons of a failed pack download as they appear on the API (`failed_download` detail). */
object PackFailure {
    const val POLICY = "policy"
    const val TOO_LARGE = "too_large"
    const val TIMEOUT = "timeout"
    const val HASH_MISMATCH = "hash_mismatch"
    const val REDIRECT_REFUSED = "redirect_refused"
    const val IO_ERROR = "io_error"
    const val TOO_MANY_PACKS = "too_many_packs"
    const val CANCELLED = "cancelled"

    fun http(status: Int): String = "http_$status"
}
