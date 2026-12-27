package dev.blockwright.serverrunner

/**
 * A running Velocity proxy with its Paper backends. [stop] (or [close]) ends all of them; without it every member's
 * own JVM shutdown hook kills that member.
 */
class ServerNetwork internal constructor(
    val proxy: VelocityProxy,
    /** Running backends by name, in their configured order. */
    val backends: Map<String, ServerProcess>,
) : AutoCloseable {
    /** The loopback port clients join. */
    val port: Int = proxy.port

    private var result: NetworkRunResult? = null

    fun backend(name: String): ServerProcess = requireNotNull(backends[name]) { "no backend \"$name\"; there are ${backends.keys}" }

    /**
     * Stops the proxy, then the backends. A member that fails to stop does not keep the others running; the first
     * failure is thrown with the rest suppressed. Never call it from a member's `onLine` listener.
     */
    @Synchronized
    fun stop(): NetworkRunResult {
        result?.let { return it }
        val ended = stopAll(listOf(proxy::stop) + backends.values.reversed().map { it::stop })
        val backendEnds = backends.keys.zip(ended.drop(1).reversed()).toMap()
        return NetworkRunResult(ended.first(), backendEnds).also { result = it }
    }

    override fun close() {
        stop()
    }

    internal companion object {
        /** Runs every stop, even after one throws. */
        fun <T> stopAll(stops: List<() -> T>): List<T> {
            val outcomes = stops.map { runCatching(it) }
            val failures = outcomes.mapNotNull { it.exceptionOrNull() }
            failures.firstOrNull()?.let { first ->
                failures.drop(1).filter { it !== first }.forEach(first::addSuppressed)
                throw first
            }
            return outcomes.map { it.getOrThrow() }
        }
    }
}
