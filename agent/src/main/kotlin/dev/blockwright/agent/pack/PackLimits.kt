package dev.blockwright.agent.pack

import java.time.Duration

/** What a pack download may cost; [maxBytes] is the cap vanilla 26.3 passes to its own download (250 MiB). */
data class PackLimits(
    val maxBytes: Long = DEFAULT_MAX_BYTES,
    val connect: Duration = Duration.ofSeconds(10),
    val deadline: Duration = Duration.ofSeconds(60),
    val stall: Duration = Duration.ofSeconds(15),
) {
    companion object {
        const val DEFAULT_MAX_BYTES = 262_144_000L
    }
}
