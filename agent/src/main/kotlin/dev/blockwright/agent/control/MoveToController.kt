package dev.blockwright.agent.control

import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.MoveTo
import kotlin.math.hypot

/**
 * Walks in a straight line by holding forward (and jump when blocked) while turning towards the target: input only,
 * the position is never written. Arrival is within `tolerance` blocks horizontally. It fails after `timeoutTicks`, or
 * when the distance has not shrunk for [stuckTicks] ticks. Client thread only: [tick] after the player's tick,
 * [apply] right before vanilla reads the movement keys.
 */
class MoveToController(private val stuckTicks: Int = STUCK_TICKS) {
    private class Walk(val request: MoveTo, val finished: (ControlMessage) -> Unit) {
        var ticks = 0
        var best = Double.MAX_VALUE
        var withoutProgress = 0
    }

    private var walk: Walk? = null
    private var forward = false
    private var jump = false
    private var releasePending = false

    val isActive: Boolean get() = walk != null

    /** False while another walk is running. */
    fun start(request: MoveTo, finished: (ControlMessage) -> Unit): Boolean {
        if (walk != null) return false
        walk = Walk(request, finished)
        return true
    }

    fun tick(body: MoveBody) {
        val current = walk ?: return
        val dx = current.request.x - body.x
        val dz = current.request.z - body.z
        val distance = hypot(dx, dz)
        if (distance <= current.request.tolerance) return end(Done(current.request.id))
        if (++current.ticks > current.request.timeoutTicks) return fail("did not arrive within ${current.request.timeoutTicks} ticks")
        if (distance < current.best - PROGRESS) {
            current.best = distance
            current.withoutProgress = 0
        } else if (++current.withoutProgress >= stuckTicks) {
            return fail("no progress for $stuckTicks ticks")
        }
        body.faceYaw(LookAngles.yaw(dx, dz))
        forward = true
        jump = body.horizontalCollision && body.onGround
    }

    /** Ends the walk with `move_failed`, for example when the player left the world. */
    fun cancel(reason: String) {
        if (walk != null) fail(reason)
    }

    fun apply(keys: MoveKeys) {
        if (walk == null && !releasePending) return
        keys.hold(forward, jump)
        if (walk == null) releasePending = false
    }

    private fun fail(reason: String) = end(ErrorMessage(ErrorCode.MOVE_FAILED, reason, walk?.request?.id))

    private fun end(result: ControlMessage) {
        val finished = walk?.finished
        walk = null
        forward = false
        jump = false
        releasePending = true
        finished?.invoke(result)
    }

    private companion object {
        const val STUCK_TICKS = 40
        const val PROGRESS = 0.01
    }
}
