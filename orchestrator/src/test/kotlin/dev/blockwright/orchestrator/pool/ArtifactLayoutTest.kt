package dev.blockwright.orchestrator.pool

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

class ArtifactLayoutTest {
    private val root = Path.of("artifacts")

    @Test
    fun twoRunsOnOneRootNeverShareADirectoryForTheSameClientId() {
        assertNotEquals(ArtifactLayout(root).dir("c1"), ArtifactLayout(root).dir("c1"))
    }

    @Test
    fun insideOneRunTheDirectoryIsStablePerClientAndDistinctBetweenClients() {
        val layout = ArtifactLayout(root)
        assertEquals(layout.dir("c1"), layout.dir("c1"))
        assertNotEquals(layout.dir("c1"), layout.dir("c2"))
        assertTrue(layout.dir("c1").startsWith(root))
    }

    @Test
    fun anExplicitRunSegmentIsUsedAsGiven() {
        assertEquals(root.resolve("r").resolve("c1"), ArtifactLayout(root, "r").dir("c1"))
    }
}
