package dev.blockwright.agent.control

/** The keys a walk holds, set right before vanilla reads the movement input of a tick. */
fun interface MoveKeys {
    fun hold(forward: Boolean, jump: Boolean)
}
