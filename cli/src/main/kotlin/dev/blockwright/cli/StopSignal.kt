package dev.blockwright.cli

import sun.misc.Signal
import sun.misc.SignalHandler
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Turns Ctrl+C (INT) and SIGTERM into a release of [await], so a long-running command can close what it opened and
 * return 0. A second signal goes to the handler this one replaced (the JVM's own: it exits, and its shutdown hook waits
 * for the close already in progress); where there was none the JVM is exited with 128 + the signal number. Closing it
 * restores the handler it replaced. [handle] installs one handler and returns the one it replaced.
 */
internal class StopSignal(
    private val handle: (Signal, SignalHandler) -> SignalHandler? = { signal, handler -> Signal.handle(signal, handler) },
) : AutoCloseable {
    private val latch = CountDownLatch(1)
    private val signalled = AtomicBoolean(false)
    private val installed = ArrayList<Pair<Signal, SignalHandler?>>()
    private val replaced = ConcurrentHashMap<String, SignalHandler>()

    init {
        // TERM may not exist on Windows or with -Xrs: whatever cannot be hooked keeps its default.
        SIGNALS.forEach { name ->
            runCatching {
                val signal = Signal(name)
                val previous = handle(signal) { onSignal(it) }
                previous?.let { replaced[name] = it }
                installed += signal to previous
            }
        }
    }

    fun await() = latch.await()

    fun stop() = latch.countDown()

    @Synchronized
    override fun close() {
        installed.forEach { (signal, previous) -> if (previous != null) runCatching { handle(signal, previous) } }
        installed.clear()
    }

    private fun onSignal(signal: Signal) {
        if (signalled.compareAndSet(false, true)) {
            stop()
            return
        }
        when (val previous = replaced[signal.name]) {
            null, SignalHandler.SIG_DFL -> Runtime.getRuntime().exit(EXIT_BASE + signal.number)
            SignalHandler.SIG_IGN -> Unit
            else -> previous.handle(signal)
        }
    }

    private companion object {
        const val EXIT_BASE = 128
        val SIGNALS = listOf("INT", "TERM")
    }
}
