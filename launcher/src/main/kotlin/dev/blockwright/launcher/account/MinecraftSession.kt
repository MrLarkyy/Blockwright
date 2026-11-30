package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import java.util.UUID

/** A Minecraft services access token and the profile it belongs to. */
class MinecraftSession(val accessToken: Secret, val expiresInSeconds: Long, val uuid: UUID, val name: String) {
    override fun toString(): String = "MinecraftSession($name, $uuid)"
}
