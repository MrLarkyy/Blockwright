package dev.blockwright.agent.control

import dev.blockwright.protocol.message.SystemMessage

/** Lets at most [perTick] system messages per client tick become events, so a chatty server cannot flood the channel. */
class SystemMessageGate(private val send: (SystemMessage) -> Unit, private val perTick: Int = PER_TICK) {
    private var sent = 0

    fun offer(line: SystemLine) {
        if (sent >= perTick) return
        sent++
        send(SystemMessage(ControlText.cap(line.text), line.key?.let { ControlText.cap(it) }))
    }

    fun tick() {
        sent = 0
    }

    companion object {
        const val PER_TICK = 8
    }
}
