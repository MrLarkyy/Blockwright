package dev.blockwright.agent.pack

import java.util.concurrent.CopyOnWriteArrayList

/** Lets the handler stop a download from another thread: [cancel] runs every registered closer, which closes the exchange. */
class PackCancel {
    @Volatile var cancelled = false
        private set

    private val closers = CopyOnWriteArrayList<() -> Unit>()

    fun cancel() {
        cancelled = true
        closers.forEach { runCatching(it) }
    }

    fun onCancel(closer: () -> Unit) {
        closers.add(closer)
        if (cancelled) runCatching(closer)
    }
}
