package dev.blockwright.serverrunner

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RconClientTest {
    private val closeables = CopyOnWriteArrayList<AutoCloseable>()

    @AfterEach
    fun cleanup() {
        closeables.forEach { it.close() }
    }

    private fun server(
        chunkSize: Int = 4096,
        oversizedFrame: Boolean = false,
        silent: Boolean = false,
        handler: (String) -> String = { "echo $it" },
    ): FakeRconServer = FakeRconServer(PASSWORD, handler, chunkSize, oversizedFrame, silent).also { closeables += it }

    private fun client(port: Int, password: String = PASSWORD, connect: kotlin.time.Duration = 5.seconds, read: kotlin.time.Duration = 5.seconds) =
        RconClient(RconEndpoint(port, password), connect, read).also { closeables += it }

    @Test
    fun runsACommandAfterLoggingIn() {
        val fake = server().start()

        assertEquals("echo list", client(fake.port).execute("list").output)
    }

    @Test
    fun refusedPasswordIsAServerRunnerException() {
        val fake = server().start()

        val error = assertThrows(ServerRunnerException::class.java) { client(fake.port, "wrong").execute("list") }

        assertTrue(error.message!!.contains("refused"))
        assertFalse(error.message!!.contains("wrong"))
    }

    @Test
    fun joinsAResponseSplitOverSeveralPackets() {
        val text = "abcdefghij".repeat(30)
        val fake = server(chunkSize = 100) { text }.start()

        val response = client(fake.port).execute("long")

        assertEquals(text, response.output)
        assertFalse(response.truncated)
    }

    @Test
    fun acceptsTheLargestFramePaperSends() {
        val body = "y".repeat(12_000)
        val fake = server(chunkSize = 12_000) { body }.start()

        assertEquals(body, client(fake.port).execute("big").output)
    }

    @Test
    fun capsALargeResponseAndStaysInSync() {
        val fake = server { if (it == "huge") "x".repeat(100_000) else "next" }.start()
        val rcon = client(fake.port)

        val huge = rcon.execute("huge")

        assertEquals(64 * 1024, huge.output.length)
        assertTrue(huge.truncated)
        assertEquals("next", rcon.execute("small").output)
    }

    @Test
    fun refusesAnOversizedFrame() {
        val fake = server(oversizedFrame = true).start()

        val error = assertThrows(ServerRunnerException::class.java) { client(fake.port).execute("list") }

        assertTrue(error.message!!.contains("frame"))
    }

    @Test
    fun givesUpWhenTheServerStaysSilent() {
        val fake = server(silent = true).start()

        assertThrows(ServerRunnerException::class.java) { client(fake.port, read = 300.milliseconds).execute("list") }
    }

    @Test
    fun waitsForAListenerThatOpensLate() {
        val port = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val fake = server()
        thread(isDaemon = true) {
            Thread.sleep(700)
            fake.start(port)
        }

        assertEquals("echo list", client(port, connect = 10.seconds).execute("list").output)
    }

    @Test
    fun noListenerFailsAfterTheConnectTimeout() {
        val port = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1")).use { it.localPort }

        assertThrows(ServerRunnerException::class.java) { client(port, connect = 400.milliseconds).execute("list") }
    }

    @Test
    fun concurrentCallsDoNotInterleave() {
        val fake = server { Thread.sleep(20); "reply $it" }.start()
        val rcon = client(fake.port)
        val failures = CopyOnWriteArrayList<String>()

        val threads = (1..2).map { n ->
            thread {
                repeat(10) { i ->
                    val command = "t$n-$i"
                    if (rcon.execute(command).output != "reply $command") failures += command
                }
            }
        }
        threads.forEach { it.join(20_000) }

        assertEquals(emptyList<String>(), failures.toList())
        assertEquals(20, fake.commands.size)
    }

    @Test
    fun aClosedClientRefusesCallsAndNothingRendersThePassword() {
        val fake = server().start()
        val rcon = client(fake.port)
        rcon.execute("list")

        rcon.close()

        assertThrows(ServerRunnerException::class.java) { rcon.execute("list") }
        assertFalse(rcon.toString().contains(PASSWORD))
        assertFalse(RconEndpoint(fake.port, PASSWORD).toString().contains(PASSWORD))
    }

    private companion object {
        const val PASSWORD = "s3cret-password"
    }
}
