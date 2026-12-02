package dev.blockwright.agent.capture

import java.util.concurrent.atomic.AtomicLong

/** Counts the frames the client really rendered (not the ones the profile skipped); written on the client thread, read by any. */
class FrameCounter {
    private val rendered = AtomicLong()

    val total: Long get() = rendered.get()

    fun onRendered() {
        rendered.incrementAndGet()
    }
}
