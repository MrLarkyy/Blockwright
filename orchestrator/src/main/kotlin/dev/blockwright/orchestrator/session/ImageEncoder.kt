package dev.blockwright.orchestrator.session

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.IIOImage
import javax.imageio.ImageIO

/** Turns the agent's PNG into the format asked for; PNG passes through unchanged. */
object ImageEncoder {
    private const val WEBP_MIME = "image/webp"

    fun encode(png: ByteArray, format: ImageFormat): ByteArray = when (format) {
        ImageFormat.PNG -> png
        ImageFormat.WEBP -> webp(png)
    }

    private fun webp(png: ByteArray): ByteArray {
        val image = decode(png)
        try {
            val writer = ImageIO.getImageWritersByMIMEType(WEBP_MIME).asSequence().firstOrNull()
                ?: throw SessionException.UnsupportedFormat("this build cannot write webp")
            try {
                val out = ByteArrayOutputStream()
                ImageIO.createImageOutputStream(out).use { stream ->
                    writer.output = stream
                    writer.write(null, IIOImage(image, null, null), null)
                }
                return out.toByteArray()
            } finally {
                writer.dispose()
            }
        } catch (_: UnsatisfiedLinkError) {
            throw SessionException.UnsupportedFormat("the webp codec is not available on this platform")
        } catch (_: NoClassDefFoundError) {
            throw SessionException.UnsupportedFormat("the webp codec is not available on this platform")
        }
    }

    private fun decode(png: ByteArray): BufferedImage = try {
        ImageIO.read(ByteArrayInputStream(png))
    } catch (_: IOException) {
        null
    } ?: throw SessionException.AgentFailed("the screenshot is not a valid image")
}
