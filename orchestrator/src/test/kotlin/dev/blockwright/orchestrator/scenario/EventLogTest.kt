package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.orchestrator.session.SessionHarness
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class EventLogTest {
    private fun event(seq: Long) = ApiEvent(seq, ApiEventType.SYSTEM_MESSAGE, "s")

    private fun log(count: Int) = EventLog().also { log -> (1..count).forEach { log.add(event(it.toLong())) } }

    @Test
    fun `discarding keeps the positions of what is left`() {
        val log = log(5)

        log.discardBefore(3)

        assertEquals(5, log.size)
        assertEquals(2, log.held)
        assertEquals(3, log.find(0) { true }?.index)
        assertEquals(5L, log.find(4) { true }?.value?.seq)
        assertNull(log.find(0) { it.seq == 1L })
    }

    @Test
    fun `discarding past the end or twice is harmless and later events get later positions`() {
        val log = log(2)

        log.discardBefore(10)
        log.discardBefore(1)
        log.add(event(3))

        assertEquals(3, log.size)
        assertEquals(1, log.held)
        assertEquals(2, log.find(0) { true }?.index)
    }

    @Test
    fun `a long run holds only what the next step can still ask for`() {
        val harness = SessionHarness()
        try {
            val log = log(1000)
            val executor = StepExecutor(harness.service, "s", "p", ScenarioTarget("h", 1), null, log, null)

            runBlocking {
                executor.execute(0, WaitStep(ticks = 1))
                executor.execute(1, WaitStep(ticks = 1))
            }

            assertEquals(0, log.held)
            assertEquals(1000, log.size)
        } finally {
            harness.close()
        }
    }
}
