package dev.blockwright.launcher.natives

import dev.blockwright.launcher.download.DownloadException
import dev.blockwright.launcher.manifest.Artifact
import dev.blockwright.launcher.manifest.Library
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Version JSONs list LWJGL natives for x86_64 Linux only, so on Linux ARM64 each `natives-linux` jar is replaced by
 * the stock LWJGL `natives-linux-arm64` jar of the same module and version, pinned by the launcher build
 * (`linux-arm64-natives.json`, generated from Gradle's resolved `linuxArm64Natives` configuration).
 */
@Serializable
data class LinuxArm64Natives(val artifacts: List<PinnedNative>) {
    init {
        require(artifacts.isNotEmpty()) { "no artifacts are listed" }
        artifacts.forEach {
            require(SHA1.matches(it.sha1) && it.size > 0) { "artifact ${it.coordinates} has no valid pin" }
            require(it.coordinates.split(':').size == 3) { "artifact ${it.coordinates} is not group:module:version" }
        }
    }

    /**
     * The jar to use instead of [library]'s, or null when it is no LWJGL Linux native. An LWJGL native without a pin
     * of its module and version is an error: Mojang's x86_64 jar cannot load here.
     */
    fun replacement(library: Library): Artifact? {
        val parts = library.name.split(':')
        if (parts.size != 4 || parts[0] != LWJGL_GROUP || parts[3] != MOJANG_CLASSIFIER) return null
        val wanted = "${parts[0]}:${parts[1]}:${parts[2].substringBefore(MOJANG_VERSION_SUFFIX)}"
        val pin = artifacts.firstOrNull { it.coordinates == wanted }
            ?: throw DownloadException("this build pins no Linux ARM64 native for ${library.name}")
        return Artifact(pin.path, pin.sha1, pin.size, pin.url)
    }

    companion object {
        const val RESOURCE = "/dev/blockwright/launcher/natives/linux-arm64-natives.json"
        private const val LWJGL_GROUP = "org.lwjgl"
        private const val MOJANG_CLASSIFIER = "natives-linux"
        private const val MOJANG_VERSION_SUFFIX = "-mojang-"
        private val SHA1 = Regex("[0-9a-f]{40}")
        private val json = Json { ignoreUnknownKeys = true }

        fun pinned(): LinuxArm64Natives {
            val text = LinuxArm64Natives::class.java.getResourceAsStream(RESOURCE)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: throw DownloadException("the launcher was built without $RESOURCE")
            return parse(text)
        }

        fun parse(text: String): LinuxArm64Natives = try {
            json.decodeFromString<LinuxArm64Natives>(text)
        } catch (e: SerializationException) {
            throw DownloadException("invalid Linux ARM64 natives pin: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw DownloadException("invalid Linux ARM64 natives pin: ${e.message}", e)
        }
    }
}
