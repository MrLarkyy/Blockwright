package dev.blockwright.agent.pack

import net.minecraft.SharedConstants
import net.minecraft.client.Minecraft
import net.minecraft.server.packs.PackType

/** Reads the session and game version from the running client for [PackRequestHeaders]. */
object MinecraftPackHeaders {
    fun current(): Map<String, String> {
        val user = Minecraft.getInstance().user
        val version = SharedConstants.getCurrentVersion()
        return PackRequestHeaders.of(
            user.name,
            user.profileId,
            version.name(),
            version.id(),
            version.packVersion(PackType.CLIENT_RESOURCES).toString(),
        )
    }
}
