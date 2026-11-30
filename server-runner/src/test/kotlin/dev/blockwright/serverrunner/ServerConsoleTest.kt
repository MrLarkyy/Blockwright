package dev.blockwright.serverrunner

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList

class ServerConsoleTest {
    private val closeables = CopyOnWriteArrayList<AutoCloseable>()

    @AfterEach
    fun cleanup() {
        closeables.forEach { it.close() }
    }

    private fun console(handler: (String) -> String = FakeConsoleHandler()): Pair<ServerConsole, FakeRconServer> {
        val fake = FakeRconServer(PASSWORD, handler).start().also { closeables += it }
        val rcon = RconClient(RconEndpoint(fake.port, PASSWORD)).also { closeables += it }
        return ServerConsole(rcon) to fake
    }

    @Test
    fun successFailureAndUnparsedCommandsMapToStatuses() {
        val (console, _) = console()

        val ok = console.run("time query daytime")
        val failed = console.run("fail please")
        val invalid = console.run("nonsense_cmd")

        assertEquals(ConsoleResult("time query daytime", "The time is 1000", ConsoleStatus.OK, 1000, false), ok)
        assertEquals(ConsoleStatus.FAILED, failed.status)
        assertEquals(0, failed.result)
        assertEquals(ConsoleStatus.INVALID, invalid.status)
        assertEquals(null, invalid.result)
    }

    @Test
    fun storageChatterIsNotPartOfTheOutputAndEachRunResetsTheMarker() {
        val (console, fake) = console()

        val first = console.run("fail please")
        val second = console.run("nonsense_cmd")

        assertFalse(first.output.contains("blockwright:console"))
        assertEquals(ConsoleStatus.INVALID, second.status)
        assertEquals(6, fake.commands.size)
        assertTrue(fake.commands[0].startsWith("data merge storage"))
        assertTrue(fake.commands[1].endsWith(" run fail please"))
        assertTrue(fake.commands[2].startsWith("data get storage"))
    }

    @Test
    fun aLargeOutputIsFlaggedTruncated() {
        val (console, _) = console()

        val result = console.run("huge")

        assertTrue(result.truncated)
        assertEquals(64 * 1024, result.output.length)
    }

    @Test
    fun anUnreadableStatusIsAnError() {
        val (console, _) = console { "Storage blockwright:console has no data" }

        assertThrows(ServerRunnerException::class.java) { console.run("list") }
    }

    @Test
    fun badCommandsNeverReachTheServer() {
        val (console, fake) = console()

        listOf("", "  ", "say a\nstop", "say a\rb", "say a\u0000b", "x".repeat(1400), "é".repeat(700)).forEach { command ->
            assertThrows(IllegalArgumentException::class.java) { console.run(command) }
        }
        assertTrue(fake.commands.isEmpty())
        assertEquals(ConsoleStatus.OK, console.run("x".repeat(1300)).status)
        assertEquals(ConsoleStatus.OK, console.run("é".repeat(600)).status)
    }

    @Test
    fun concurrentRunsNeverSeeEachOthersStatus() {
        val handler = FakeConsoleHandler()
        val (console, _) = console { command -> Thread.sleep(3); handler(command) }
        val wrong = CopyOnWriteArrayList<String>()

        val threads = listOf("fail please" to ConsoleStatus.FAILED, "time query daytime" to ConsoleStatus.OK).map { (command, expected) ->
            kotlin.concurrent.thread {
                repeat(15) { if (console.run(command).status != expected) wrong += command }
            }
        }
        threads.forEach { it.join(30_000) }

        assertEquals(emptyList<String>(), wrong.toList())
    }

    private companion object {
        const val PASSWORD = "pw-for-test"
    }
}
