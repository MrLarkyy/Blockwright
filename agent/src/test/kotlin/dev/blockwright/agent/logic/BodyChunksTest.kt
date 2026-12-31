package dev.blockwright.agent.logic

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class BodyChunksTest {
    /** A body at the origin corner reaches into four chunks; with one missing the player would fall there. */
    @ParameterizedTest
    @CsvSource("-1,-1", "-1,0", "0,-1", "0,0")
    fun `a body on a chunk corner waits for every chunk it reaches into`(missingX: Int, missingZ: Int) {
        assertFalse(BodyChunks.all(-0.3, 0.3, -0.3, 0.3) { x, z -> x != missingX || z != missingZ })
    }

    @Test
    fun `a body inside one chunk needs no neighbour`() {
        assertTrue(BodyChunks.all(16.2, 16.8, -15.8, -15.2) { x, z -> x == 1 && z == -1 })
    }
}
