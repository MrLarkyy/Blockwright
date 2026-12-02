package dev.blockwright.cli

import sun.misc.Signal
import sun.misc.SignalHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Turns Ctrl+C (INT) and SIGTERM into a release of [await], so a long-running command can close what it opened and
 * return 0. The second signal puts the JVM default back and raises it again: the JVM exits, and its shutdown hook waits
 * for the close already in progress. [handle] installs one handler and returns the one it replaced.
 */
internal class StopSignal(
    private val handle: (Signal, SignalHandler) -> SignalHandler? = { signal, handler -> Signal.handle(signal, handler) },
) : AutoCloseable {
    private val latch = CountDownLatch(1)
    private val signalled = AtomicBoolean(false)
    private val installed = ArrayList<Pair<Signal, SignalHandler?>>()

    init {
        // TERM may not exist on Windows or with -Xrs: whatever cannot be hooked keeps its default.
        SIGNALS.forEach { name ->
            runCatching {
                val signal = Signal(name)
                installed += signal to handle(signal) { onSignal(it) }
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
        } else {
            runCatching {
                Signal.handle(signal, SignalHandler.SIG_DFL)
                Signal.raise(signal)
            }
        }
    }

    private companion object {
        val SIGNALS = listOf("INT", "TERM")
    }
}
