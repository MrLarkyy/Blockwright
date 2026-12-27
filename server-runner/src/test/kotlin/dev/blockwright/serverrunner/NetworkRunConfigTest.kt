package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path

class NetworkRunConfigTest {
    private fun proxy(port: Int? = null, artifacts: String = "out/proxy") =
        ProxyRunConfig(version = "3.4.0", cacheRoot = Path.of("cache"), artifactDir = Path.of(artifacts), port = port)

    private fun backend(name: String, port: Int? = null, artifacts: String = "out/$name") = NetworkBackend(
        name,
        ServerRunConfig(version = "26.3", cacheRoot = Path.of("cache"), artifactDir = Path.of(artifacts), port = port),
    )

    private fun assertRefusal(field: String, backends: List<NetworkBackend>, proxy: ProxyRunConfig = proxy()) {
        val failure = assertThrows(IllegalArgumentException::class.java) { NetworkRunConfig(proxy, backends) }
        assertTrue(failure.message.orEmpty().contains(field), failure.message)
    }

    @Test
    fun networkWithoutBackendsIsRefused() {
        assertRefusal("backends", emptyList())
    }

    @ParameterizedTest
    @ValueSource(strings = ["try", "Lobby", "a\"b", "", "-lobby", "abcdefghijklmnopqrstuvwxyzabcdefg"])
    fun backendNameThatIsNoSafeTomlKeyIsRefused(name: String) {
        assertRefusal("backend name", listOf(backend(name, artifacts = "out/one")))
    }

    @Test
    fun repeatedBackendNameIsRefused() {
        assertRefusal("names must be unique", listOf(backend("lobby", artifacts = "out/a"), backend("lobby", artifacts = "out/b")))
    }

    @Test
    fun artifactDirSharedThroughAnotherSpellingIsRefused() {
        assertRefusal("artifactDir", listOf(backend("lobby", artifacts = "out/x/../proxy")))
    }

    @Test
    fun portPinnedTwiceIsRefused() {
        assertRefusal("port", listOf(backend("lobby", port = 25600)), proxy(port = 25600))
    }
}
