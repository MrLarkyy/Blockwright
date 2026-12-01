package dev.blockwright.agent.pack

import java.util.UUID

/** The identity headers vanilla's pack download sends (`DownloadedPackSource.createDownloadHeaders`); never the access token. */
object PackRequestHeaders {
    fun of(username: String, uuid: UUID, versionName: String, versionId: String, packFormat: String): Map<String, String> = mapOf(
        "X-Minecraft-Username" to username,
        "X-Minecraft-UUID" to uuid.toString().replace("-", ""),
        "X-Minecraft-Version" to versionName,
        "X-Minecraft-Version-ID" to versionId,
        "X-Minecraft-Pack-Format" to packFormat,
        "User-Agent" to "Minecraft Java/$versionName",
    )
}
