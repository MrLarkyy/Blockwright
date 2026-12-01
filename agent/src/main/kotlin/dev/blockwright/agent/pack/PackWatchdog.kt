package dev.blockwright.agent.pack

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Ends a download that stalls or outlives its deadline by calling [abort]; [tripped] says why, once. */
internal class PackWatchdog(private val limits: PackLimits, private val abort: () -> Unit) : AutoCloseable {
    private val startNanos = System.nanoTime()
    private val reason = AtomicReference<String?>(null)
    @Volatile private var lastProgressNanos = startNanos
    private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "blockwright-pack-watchdog").apply { isDaemon = true }
    }

    init {
        val tick = (limits.stall.toMillis() / TICKS_PER_STALL).coerceIn(MIN_TICK_MILLIS, MAX_TICK_MILLIS)
        timer.scheduleWithFixedDelay(::check, tick, tick, TimeUnit.MILLISECONDS)
    }

    val tripped: String? get() = reason.get()

    fun progress() {
        lastProgressNanos = System.nanoTime()
    }

    fun trip(why: String) {
        if (reason.compareAndSet(null, why)) abort()
    }

    private fun check() {
        val now = System.nanoTime()
        when {
            now - startNanos > limits.deadline.toNanos() -> trip(PackFailure.TIMEOUT)
            now - lastProgressNanos > limits.stall.toNanos() -> trip(PackFailure.TIMEOUT)
        }
    }

    override fun close() {
        timer.shutdownNow()
    }

    private companion object {
        const val TICKS_PER_STALL = 5
        const val MIN_TICK_MILLIS = 10L
        const val MAX_TICK_MILLIS = 250L
    }
}
