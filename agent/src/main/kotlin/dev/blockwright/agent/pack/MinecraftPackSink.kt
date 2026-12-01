package dev.blockwright.agent.pack

import dev.blockwright.protocol.message.PackStatus
import net.minecraft.network.Connection
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket.Action
import java.util.UUID

/** Sends the statuses as vanilla's `ServerboundResourcePackPacket`, while the connection is still up. */
class MinecraftPackSink : PackStatusSink {
    override fun send(connection: Any, id: UUID, status: PackStatus) {
        val target = connection as Connection
        if (target.isConnected) target.send(ServerboundResourcePackPacket(id, action(status)))
    }

    private fun action(status: PackStatus): Action = when (status) {
        PackStatus.ACCEPTED -> Action.ACCEPTED
        PackStatus.DOWNLOADED -> Action.DOWNLOADED
        PackStatus.SUCCESSFULLY_LOADED -> Action.SUCCESSFULLY_LOADED
        PackStatus.DECLINED -> Action.DECLINED
        PackStatus.FAILED_DOWNLOAD -> Action.FAILED_DOWNLOAD
        PackStatus.INVALID_URL -> Action.INVALID_URL
        PackStatus.DISCARDED -> Action.DISCARDED
        PackStatus.FAILED_RELOAD -> Action.FAILED_RELOAD
    }
}
