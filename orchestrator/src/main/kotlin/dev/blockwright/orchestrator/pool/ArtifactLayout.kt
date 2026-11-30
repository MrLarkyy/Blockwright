package dev.blockwright.orchestrator.pool

import java.nio.file.Path
import java.util.UUID

/** Where one pool's clients keep their run files: `<root>/<run>/<id>`, with a run segment fresh for every instance. */
class ArtifactLayout(root: Path, run: String = UUID.randomUUID().toString().take(RUN_ID_LENGTH)) {
    private val base: Path = root.resolve(run)

    fun dir(clientId: String): Path = base.resolve(clientId)

    private companion object {
        const val RUN_ID_LENGTH = 8
    }
}
