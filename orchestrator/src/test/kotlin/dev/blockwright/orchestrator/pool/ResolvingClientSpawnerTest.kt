package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.ResolvedVersion
import dev.blockwright.launcher.launch.LaunchProfile
import dev.blockwright.launcher.manifest.ManifestJson
import dev.blockwright.launcher.manifest.VersionDetails
import dev.blockwright.orchestrator.control.AgentLink
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ResolvingClientSpawnerTest {
    private val details = ManifestJson.json.decodeFromString(
        VersionDetails.serializer(),
        """{"id":"t","mainClass":"m","downloads":{"client":{"sha1":"00","size":1,"url":"https://example.invalid/c.jar"}}}""",
    )
    private val version = ResolvedVersion("t", "m", Path.of("c.jar"), emptyList(), Path.of("n"), null, null, null, details)
    private val request = SpawnRequest("127.0.0.1", 25565, "bw_test", LaunchProfile.LOGIC)
    private val client = object : PooledClient {
        override val pid: Long? = null
        override val link: CompletableFuture<AgentLink> = CompletableFuture()
        override val exited: CompletableFuture<Int?> = CompletableFuture()

        override fun stop() = Unit
    }

    @Test
    fun resolvesOnTheFirstSpawnOnlyAndReusesTheSpawner() {
        val resolves = AtomicInteger()
        val built = AtomicInteger()
        val spawner = ResolvingClientSpawner(
            resolve = { resolves.incrementAndGet(); version },
            spawnerFor = { built.incrementAndGet(); ClientSpawner { _, _, _ -> client } },
        )
        assertEquals(0, resolves.get())

        assertSame(client, spawner.spawn("a", request) {})
        assertSame(client, spawner.spawn("b", request) {})

        assertEquals(1, resolves.get())
        assertEquals(1, built.get())
    }

    @Test
    fun aFailedResolutionReachesTheCallerAndIsTriedAgain() {
        val resolves = AtomicInteger()
        val spawner = ResolvingClientSpawner(
            resolve = { if (resolves.incrementAndGet() == 1) throw IOException("offline") else version },
            spawnerFor = { ClientSpawner { _, _, _ -> client } },
        )

        val failure = assertThrows(IOException::class.java) { spawner.spawn("a", request) {} }
        assertEquals("offline", failure.message)
        assertSame(client, spawner.spawn("b", request) {})
        assertEquals(2, resolves.get())
    }

    @Test
    fun closingDoesNotWaitForAResolutionUnderWayAndNoSpawnFinishesAfterIt() {
        val resolving = CountDownLatch(1)
        val release = CountDownLatch(1)
        val spawner = ResolvingClientSpawner(
            resolve = { resolving.countDown(); release.await(); version },
            spawnerFor = { ClientSpawner { _, _, _ -> client } },
        )
        val spawn = CompletableFuture.supplyAsync { spawner.spawn("a", request) {} }
        assertTrue(resolving.await(5, TimeUnit.SECONDS))

        CompletableFuture.runAsync { spawner.close() }.get(2, TimeUnit.SECONDS)
        release.countDown()

        assertThrows(ExecutionException::class.java) { spawn.get(5, TimeUnit.SECONDS) }
        assertThrows(IllegalStateException::class.java) { spawner.spawn("b", request) {} }
    }
}
