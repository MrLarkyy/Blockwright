package dev.blockwright.protocol

/** Every change to a message, field, error code or close code bumps [CURRENT]; there is no compatibility between versions. */
object ProtocolVersion {
    const val CURRENT = 2

    /** Null when [remote] is the version [supported]; else the text both sides show for the refusal. */
    fun check(remote: Int, supported: Int = CURRENT): String? =
        if (remote == supported) null else "agent speaks protocol $remote, orchestrator $supported"
}
