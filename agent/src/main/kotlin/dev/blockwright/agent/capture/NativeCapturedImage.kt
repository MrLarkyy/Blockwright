package dev.blockwright.agent.capture

import com.mojang.blaze3d.platform.NativeImage
import java.nio.file.Path

/** A [NativeImage] copy of the main render target; its pixels are off-heap and independent of the GPU, so any thread may write it. */
class NativeCapturedImage(private val image: NativeImage) : CapturedImage {
    override val width: Int get() = image.width
    override val height: Int get() = image.height

    override fun writePng(target: Path) = image.writeToFile(target)

    override fun close() = image.close()
}
