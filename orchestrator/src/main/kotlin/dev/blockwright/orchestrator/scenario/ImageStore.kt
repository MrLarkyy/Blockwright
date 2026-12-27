package dev.blockwright.orchestrator.scenario

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The images of one run, written under `images/` of its artefact directory. */
internal class ImageStore(private val artefacts: Path) {
    private val images = ArrayList<ScenarioImage>()

    /** Writes [bytes] as `images/<name>.png`; a file is either listed by [list] and complete on disk, or absent. */
    suspend fun save(step: Int, name: String, bytes: ByteArray, width: Int, height: Int, complete: Boolean) {
        withContext(Dispatchers.IO) {
            val directory = Files.createDirectories(artefacts.resolve(DIRECTORY))
            val part = directory.resolve("$name.png.part")
            try {
                Files.write(part, bytes)
                synchronized(images) {
                    Files.move(part, directory.resolve("$name.png"), StandardCopyOption.REPLACE_EXISTING)
                    images += ScenarioImage(step, name, "$DIRECTORY/$name.png", width, height, complete)
                }
            } finally {
                Files.deleteIfExists(part)
            }
        }
    }

    /** In step order, each naming the client of its step in [stepClients], if any. */
    fun list(stepClients: Map<Int, String>): List<ScenarioImage> =
        synchronized(images) { images.sortedBy { it.step }.map { it.copy(client = stepClients[it.step]) } }

    private companion object {
        const val DIRECTORY = "images"
    }
}
