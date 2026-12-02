package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sun.misc.Signal
import sun.misc.SignalHandler
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class StopSignalTest {
    private val none = SignalHandler { }

    @Test
    fun stopReleasesAnAwaitingThread() {
        val stop = StopSignal { _, _ -> null }
        val waiting = CompletableFuture.runAsync { stop.await() }
        Thread.sleep(50)
        assertFalse(waiting.isDone)

        stop.stop()

        waiting.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun stopIsIdempotentAndAnAwaitAfterItReturnsAtOnce() {
        val stop = StopSignal { _, _ -> null }

        stop.stop()
        stop.stop()

        CompletableFuture.runAsync { stop.await() }.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun closeRestoresThePreviousHandlers() {
        val calls = mutableListOf<Pair<String, SignalHandler>>()
        val stop = StopSignal { signal, handler ->
            calls += signal.name to handler
            none
        }
        assertEquals(listOf("INT", "TERM"), calls.map { it.first })

        stop.close()
        stop.close()

        assertEquals(listOf("INT", "TERM", "INT", "TERM"), calls.map { it.first })
        assertTrue(calls.drop(2).all { it.second === none })
    }

    @Test
    fun aSignalThatCannotBeHookedLeavesTheRestWorking() {
        val stop = StopSignal { signal, _ -> if (signal.name == "INT") error("no INT here") else null }

        stop.stop()
        stop.await()
    }

    @Test
    fun theSecondSignalGoesToTheHandlerItReplaced() {
        val installed = mutableMapOf<String, SignalHandler>()
        val handled = mutableListOf<String>()
        val jvm = SignalHandler { handled += it.name }
        val stop = StopSignal { signal, handler ->
            installed[signal.name] = handler
            jvm
        }
        val int = Signal("INT")

        installed.getValue("INT").handle(int)
        assertEquals(emptyList<String>(), handled)
        stop.await()

        installed.getValue("INT").handle(int)
        assertEquals(listOf("INT"), handled)
        installed.getValue("TERM").handle(Signal("TERM"))
        assertEquals(listOf("INT", "TERM"), handled)
    }

    @Test
    fun aRealInterruptReleasesTheAwait() {
        StopSignal().use { stop ->
            val waiting = CompletableFuture.runAsync { stop.await() }

            Signal.raise(Signal("INT"))

            waiting.get(10, TimeUnit.SECONDS)
        }
    }
}
