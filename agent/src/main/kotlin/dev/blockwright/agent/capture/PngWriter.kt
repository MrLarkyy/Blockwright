package dev.blockwright.agent.capture

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

/** Writes `<id>.png` so a reader never sees half a file: a temp file in the same directory, then an atomic move. */
object PngWriter {
    /** The size of the written file, or null when [cancelled] was set before the move (the temp file is gone then). */
    fun write(directory: Path, id: Long, image: CapturedImage, cancelled: AtomicBoolean): Long? {
        Files.createDirectories(directory)
        val temp = directory.resolve("$id.part.png")
        val target = directory.resolve("$id.png")
        try {
            image.writePng(temp)
            if (cancelled.get()) return null
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            val size = Files.size(target)
            if (cancelled.get()) {
                Files.deleteIfExists(target)
                return null
            }
            return size
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}
