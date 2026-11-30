package dev.blockwright.orchestrator.control

import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean

/** One launch's token and the future of its link; the token admits exactly one connection. */
internal class Expectation(token: String, val link: CompletableFuture<AgentLink>) {
    private val expected = token.toByteArray(Charsets.UTF_8)
    private val claimed = AtomicBoolean()

    fun matches(presented: String): Boolean = MessageDigest.isEqual(presented.toByteArray(Charsets.UTF_8), expected)

    /** True for the first caller only. */
    fun claim(): Boolean = claimed.compareAndSet(false, true)

    val isClaimed: Boolean get() = claimed.get()
}
