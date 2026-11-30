package dev.blockwright.agent.control

import net.minecraft.client.Options

/** The same key mappings the movement tracer presses, so vanilla input handling runs unchanged. */
class OptionsMoveKeys(private val options: Options) : MoveKeys {
    override fun hold(forward: Boolean, jump: Boolean) {
        options.keyUp.setDown(forward)
        options.keyJump.setDown(jump)
    }
}
