package dev.blockwright.agent.control

import net.minecraft.client.player.LocalPlayer

class LocalPlayerBody(private val player: LocalPlayer) : MoveBody {
    override val x: Double get() = player.x
    override val z: Double get() = player.z
    override val onGround: Boolean get() = player.onGround()
    override val horizontalCollision: Boolean get() = player.horizontalCollision

    override fun faceYaw(degrees: Float) {
        player.yRot = degrees
    }
}
