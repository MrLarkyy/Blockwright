package dev.blockwright.serverrunner

import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Force-kills a process and its descendants; the snapshot catches children that outlive their parent. Every kill is
 * sent before the first wait, so an interrupted wait (InterruptedException) still leaves nothing alive.
 */
object ProcessTree {
    fun kill(process: Process, descendants: List<ProcessHandle> = emptyList(), wait: Long = 10, unit: TimeUnit = TimeUnit.SECONDS) {
        val all = killAll(descendants + process.descendants().toList())
        process.destroyForcibly()
        process.waitFor(wait, unit)
        await(all, wait, unit)
    }

    /** For a process this JVM did not launch, such as the server of an owner that is gone. */
    fun kill(handle: ProcessHandle, wait: Long = 10, unit: TimeUnit = TimeUnit.SECONDS) {
        val all = killAll(handle.descendants().toList())
        handle.destroyForcibly()
        await(listOf(handle) + all, wait, unit)
    }

    private fun killAll(descendants: List<ProcessHandle>): List<ProcessHandle> =
        descendants.distinctBy { it.pid() }.onEach { it.destroyForcibly() }

    private fun await(handles: List<ProcessHandle>, wait: Long, unit: TimeUnit) {
        handles.forEach { handle ->
            // Only a timeout or failure is ignored; an interrupt reaches the caller, every kill was already sent.
            try {
                handle.onExit().get(wait, unit)
            } catch (_: TimeoutException) {
            } catch (_: ExecutionException) {
            }
        }
    }
}
