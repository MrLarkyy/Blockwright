package dev.blockwright.orchestrator.session

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/**
 * The PNG files the agent leaves in its screenshot directory. The path is built from the orchestrator's own request id,
 * never from anything the agent sent; a link, a special file or a size the agent did not announce is refused.
 */
object ScreenshotFiles {
    /** The agent's screenshot directory under its game directory. */
    const val DIRECTORY = "blockwright-screenshots"
    const val MAX_BYTES: Long = 32L * 1024 * 1024

    fun path(directory: Path, requestId: Long): Path = directory.resolve("$requestId.png")

    /** The file of [requestId], which must be a regular file of exactly [expectedBytes]; throws [SessionException.AgentFailed] otherwise. */
    fun read(directory: Path, requestId: Long, expectedBytes: Long): ByteArray {
        val file = path(directory, requestId)
        try {
            val attributes = Files.readAttributes(file, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (!attributes.isRegularFile) throw SessionException.AgentFailed("the screenshot is not a regular file")
            if (attributes.size() > MAX_BYTES) throw SessionException.AgentFailed("the screenshot is larger than $MAX_BYTES bytes")
            if (attributes.size() != expectedBytes) throw SessionException.AgentFailed("the screenshot file does not match its announced size")
            return Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(attributes.size().toInt()) }
        } catch (_: IOException) {
            throw SessionException.AgentFailed("the screenshot file could not be read")
        }
    }

    /** Removes the file of [requestId] if it exists; a link is removed, never followed. */
    fun delete(directory: Path, requestId: Long) {
        try {
            Files.deleteIfExists(path(directory, requestId))
        } catch (_: IOException) {
            // Nothing else can be done; the run directory is removed when the client stops.
        }
    }
}
