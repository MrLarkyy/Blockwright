package dev.blockwright.agent.pack

/** The outcome of one pack download: the pack was read completely (and matched its hash when one was given), or why not. */
sealed interface PackDownloadResult {
    data class Verified(val size: Long) : PackDownloadResult

    data class Failed(val reason: String) : PackDownloadResult
}
