package dev.blockwright.serverrunner

import kotlin.time.Duration

/** What tells one kind of [OwnedProcess] from another: its names, how it is stopped and when it counts as ready. */
internal data class OwnedProcessSpec(
    val displayName: String,
    val threadPrefix: String,
    val stopCommand: String,
    val isReady: (String) -> Boolean,
    val stopTimeout: Duration,
    val keepRunDir: Boolean,
    /** A line that means the process will never get ready although it may stay alive. */
    val isStartFailure: (String) -> Boolean = { false },
)
