package dev.blockwright.serverrunner

/** A JVM `-Xmx` value; anything else could smuggle further arguments onto a server's command line. */
internal object HeapSize {
    private val PATTERN = Regex("[1-9][0-9]{0,5}[KkMmGg]?")

    fun requireValid(value: String) {
        require(PATTERN.matches(value)) { "invalid maxHeap \"$value\" (e.g. 1G, 512M)" }
    }
}
