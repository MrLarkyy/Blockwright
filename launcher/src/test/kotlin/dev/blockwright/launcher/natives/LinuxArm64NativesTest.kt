package dev.blockwright.launcher.natives

import dev.blockwright.launcher.download.DownloadException
import dev.blockwright.launcher.manifest.Artifact
import dev.blockwright.launcher.manifest.Library
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class LinuxArm64NativesTest {
    private val natives = LinuxArm64Natives.pinned()

    @Test
    fun mojangBuildSuffixResolvesToTheStockLwjglJar() {
        val replacement = natives.replacement(Library("org.lwjgl:lwjgl-freetype:3.4.3-mojang-2.15.0:natives-linux"))

        val path = "org/lwjgl/lwjgl-freetype/3.4.3/lwjgl-freetype-3.4.3-natives-linux-arm64.jar"
        val url = "https://repo.maven.apache.org/maven2/$path"
        assertEquals(Artifact(path, "6babd5ddf9b4850e91a952d494cfd22b895ce200", 1300898, url), replacement)
    }

    @ParameterizedTest
    @ValueSource(strings = ["org.lwjgl:lwjgl:3.3.3:natives-linux", "org.lwjgl:lwjgl-glfw:3.4.3:natives-linux"])
    fun lwjglNativeWithoutAPinFailsNamingTheLibrary(name: String) {
        val failure = assertThrows<DownloadException> { natives.replacement(Library(name)) }
        assertEquals("this build pins no Linux ARM64 native for $name", failure.message)
    }

    @ParameterizedTest
    @ValueSource(strings = ["org.lwjgl:lwjgl:3.4.3", "ca.weblite:java-objc-bridge:1.1:natives-linux"])
    fun otherLibrariesAreNotReplaced(name: String) {
        assertEquals(null, natives.replacement(Library(name)))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"artifacts": []}""",
            """{"artifacts": [{"coordinates": "a:b:1", "path": "p", "url": "u", "sha1": "abc", "size": 1}]}""",
            "not json",
        ],
    )
    fun unusablePinIsRefused(text: String) {
        assertThrows<DownloadException> { LinuxArm64Natives.parse(text) }
    }
}
