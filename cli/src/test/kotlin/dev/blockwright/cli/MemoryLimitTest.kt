package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MemoryLimitTest {
    @Test
    fun `a machine with 8 GiB lets the clients reserve 6144 MiB`() {
        assertEquals(6144L, MemoryLimit.defaultMiB(8L * 1024 * 1024 * 1024))
    }
}
