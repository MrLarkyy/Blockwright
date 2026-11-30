package dev.blockwright.agent

import java.util.concurrent.atomic.AtomicLong

/** An offline identity has no profile to look up: the skin lookup is answered with the default skin and counted. */
object SkinLookups {
    private val blocked = AtomicLong()

    val blockedCount: Long get() = blocked.get()

    fun blocks(identity: AgentIdentity): Boolean = identity == AgentIdentity.OFFLINE

    /** True when this lookup must not reach the session service; counts it. */
    fun onLookup(identity: AgentIdentity = AgentIdentity.current()): Boolean {
        if (!blocks(identity)) return false
        blocked.incrementAndGet()
        return true
    }
}
