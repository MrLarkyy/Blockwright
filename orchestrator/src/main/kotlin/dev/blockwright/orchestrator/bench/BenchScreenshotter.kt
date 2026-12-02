package dev.blockwright.orchestrator.bench

import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.session.ScreenshotFiles
import dev.blockwright.orchestrator.session.SessionException
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Takes the bench's screenshots over the control link of one snapshot client: each image is read from [directory] by
 * the request's own id and deleted again. The first and the latest image are kept in [artefacts] for the CI upload.
 */
class BenchScreenshotter(
    private val link: CompletableFuture<AgentLink>,
    private val directory: Path,
    private val artefacts: Path,
    private val width: Int = Screenshot.DEFAULT_WIDTH,
    private val height: Int = Screenshot.DEFAULT_HEIGHT,
) {
    private var lastId = 0L

    fun take(timeout: Duration) {
        val id = ++lastId
        try {
            val png = read(id, timeout)
            Files.createDirectories(artefacts)
            if (id == 1L) Files.write(artefacts.resolve(FIRST), png)
            Files.write(artefacts.resolve(LAST), png)
        } catch (e: IOException) {
            throw BenchException("screenshot $id could not be kept: ${e.message}")
        } finally {
            ScreenshotFiles.delete(directory, id)
        }
    }

    private fun read(id: Long, timeout: Duration): ByteArray {
        val answer = try {
            link.get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                .request(Screenshot(id, width, height), timeout)
                .get(timeout.inWholeMilliseconds + GRACE.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw BenchException("screenshot $id failed: ${e.cause?.message ?: e.cause?.javaClass?.simpleName}")
        } catch (_: TimeoutException) {
            throw BenchException("screenshot $id timed out after $timeout")
        }
        return when (answer) {
            is ScreenshotTaken -> try {
                ScreenshotFiles.read(directory, id, answer.bytes)
            } catch (e: SessionException.AgentFailed) {
                throw BenchException("screenshot $id: ${e.message}")
            }
            is ErrorMessage -> throw BenchException("screenshot $id refused: ${answer.code} ${answer.message}")
            else -> throw BenchException("screenshot $id got an unexpected answer")
        }
    }

    companion object {
        const val FIRST = "screenshot-first.png"
        const val LAST = "screenshot-last.png"
        private val GRACE = 5.seconds
    }
}
