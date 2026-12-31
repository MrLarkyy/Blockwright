package dev.blockwright.cli

import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory

/** The default of `--max-memory`: three quarters of the memory of this machine or container, the rest stays free. */
internal object MemoryLimit {
    private const val MIB = 1024L * 1024

    fun defaultMiB(totalBytes: Long = physicalBytes()): Long = (totalBytes / MIB * 3 / 4).coerceAtLeast(1)

    private fun physicalBytes(): Long =
        ManagementFactory.getPlatformMXBean(OperatingSystemMXBean::class.java).totalMemorySize
}
