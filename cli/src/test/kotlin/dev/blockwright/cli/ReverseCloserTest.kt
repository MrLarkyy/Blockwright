package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ReverseCloserTest {
    private val events = CopyOnWriteArrayList<String>()
    private val reports = CopyOnWriteArrayList<String>()
    private val closer = ReverseCloser { reports += it }

    private fun resource(name: String) = AutoCloseable { events += name }

    @Test
    fun closesLastOpenedFirstAndOnlyOnce() {
        closer.add(resource("api"))
        closer.add(resource("client"))
        closer.add(resource("http"))

        closer.closeAll()
        closer.closeAll()

        assertEquals(listOf("http", "client", "api"), events)
    }

    @Test
    fun aFailingCloseIsReportedAndTheRestStillClose() {
        closer.add(resource("api"))
        closer.add(AutoCloseable { error("boom") })

        closer.closeAll()

        assertEquals(listOf("api"), events)
        assertEquals(listOf("closing failed: boom"), reports)
    }

    @Test
    fun aResourceAddedAfterTheCloseIsClosedAtOnce() {
        closer.closeAll()
        closer.add(resource("late"))
        assertEquals(listOf("late"), events)
    }

    @Test
    fun aSecondCallerWaitsForTheCloseInProgress() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        closer.add(
            AutoCloseable {
                inside.countDown()
                release.await()
                events += "slow"
            },
        )
        val first = Thread { closer.closeAll() }.apply { start() }
        assertTrue(inside.await(5, TimeUnit.SECONDS))

        val second = Thread {
            closer.closeAll()
            events += "second returned"
        }.apply { start() }
        second.join(300)
        assertTrue(second.isAlive, "the second caller returned while the close was still running")

        release.countDown()
        first.join(5000)
        second.join(5000)
        assertEquals(listOf("slow", "second returned"), events)
    }
}
