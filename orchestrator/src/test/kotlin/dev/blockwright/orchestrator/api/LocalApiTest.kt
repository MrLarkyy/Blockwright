package dev.blockwright.orchestrator.api

import com.sun.net.httpserver.HttpServer
import dev.blockwright.launcher.download.DownloadPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** [LocalApi] with a version manifest that never answers: no Mojang download, the lookup is delayed on purpose. */
class LocalApiTest {
    @Test
    fun closingWhileTheVersionLookupIsStuckReturnsPromptlyAndRemovesTheRunDirectory(@TempDir dir: Path) {
        val asked = CountDownLatch(1)
        val never = CountDownLatch(1)
        val stuck = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") {
                asked.countDown()
                never.await()
                it.close()
            }
            start()
        }
        try {
            val runRoot = Files.createDirectory(dir.resolve("run"))
            val policy = DownloadPolicy(
                allowedHosts = listOf("127.0.0.1"),
                httpsOnly = false,
                idleTimeout = Duration.ofMinutes(5),
                attempts = 1,
            )
            val server = LocalApi.start(
                LocalApiOptions(
                    agentJar = Files.createFile(dir.resolve("agent.jar")),
                    minecraftVersion = "1.0-test",
                    cacheRoot = dir.resolve("cache"),
                    runRoot = runRoot,
                    policy = policy,
                    manifestUri = URI("http://127.0.0.1:${stuck.address.port}/manifest.json"),
                ),
            )
            assertEquals(1, Files.list(runRoot).use { it.count() })

            val created = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}/v0/sessions"))
                    .header("Authorization", "Bearer ${server.token.reveal()}")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""{"server":{"host":"127.0.0.1","port":25565},"username":"bw_stuck"}"""))
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(201, created.statusCode(), created.body())
            assertTrue(asked.await(20, TimeUnit.SECONDS), "the version lookup never started")

            val started = System.nanoTime()
            server.close()
            val seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)

            assertTrue(seconds < CLOSE_SECONDS, "close took ${seconds}s while the lookup was stuck")
            assertEquals(0, Files.list(runRoot).use { it.count() }, "the run directory is still there")
            server.close()
        } finally {
            never.countDown()
            stuck.stop(0)
        }
    }

    private companion object {
        const val CLOSE_SECONDS = 10L
    }
}
