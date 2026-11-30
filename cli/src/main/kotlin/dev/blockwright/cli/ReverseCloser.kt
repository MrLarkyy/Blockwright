package dev.blockwright.cli

/**
 * Closes what was added, last first, once. A second [closeAll] from another thread waits for the first to finish
 * instead of returning early, so a JVM shutdown during a close in progress cannot cut it short.
 */
internal class ReverseCloser(private val report: (String) -> Unit) {
    private val opened = ArrayList<AutoCloseable>()
    private var done = false

    @Synchronized
    fun <T : AutoCloseable> add(resource: T): T {
        if (done) {
            close(resource)
        } else {
            opened += resource
        }
        return resource
    }

    @Synchronized
    fun closeAll() {
        if (done) return
        done = true
        opened.reversed().forEach(::close)
        opened.clear()
    }

    private fun close(resource: AutoCloseable) {
        try {
            resource.close()
        } catch (e: Exception) {
            report("closing failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}
