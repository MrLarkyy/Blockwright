package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.OfflineUuid
import dev.blockwright.launcher.launch.Secret
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.util.UUID

/** Microsoft token -> Xbox Live -> XSTS -> Minecraft services -> ownership check -> profile. */
class MinecraftAuth(private val http: AuthHttp, private val endpoints: AuthEndpoints = AuthEndpoints.DEFAULT) {
    fun authenticate(microsoftAccess: Secret): MinecraftSession {
        val xbl = xboxToken(microsoftAccess)
        val xsts = xstsToken(xbl)
        val services = http.postJson(
            uri(endpoints.minecraftServices, "/authentication/login_with_xbox"),
            JsonObject(mapOf("identityToken" to JsonPrimitive("XBL3.0 x=${xsts.second};${xsts.first}"))),
        )
        if (services.status != 200) throw AccountException("Minecraft services refused the sign-in (${services.status})")
        val access = Secret(AuthJson.required(services.body, "access_token", "Minecraft services"))
        val expires = AuthJson.long(services.body, "expires_in") ?: DEFAULT_LIFETIME_SECONDS
        requireOwnership(access)
        val (uuid, name) = profile(access)
        return MinecraftSession(access, expires, uuid, name)
    }

    private fun xboxToken(microsoftAccess: Secret): Pair<String, String> {
        val answer = http.postJson(
            uri(endpoints.xboxLive, "/user/authenticate"),
            JsonObject(
                mapOf(
                    "Properties" to JsonObject(
                        mapOf(
                            "AuthMethod" to JsonPrimitive("RPS"),
                            "SiteName" to JsonPrimitive("user.auth.xboxlive.com"),
                            "RpsTicket" to JsonPrimitive("d=${microsoftAccess.reveal()}"),
                        ),
                    ),
                    "RelyingParty" to JsonPrimitive("http://auth.xboxlive.com"),
                    "TokenType" to JsonPrimitive("JWT"),
                ),
            ),
        )
        if (answer.status != 200) throw AccountException("Xbox Live refused the sign-in (${answer.status})")
        return tokenAndHash(answer.body, "Xbox Live")
    }

    private fun xstsToken(xbl: Pair<String, String>): Pair<String, String> {
        val answer = http.postJson(
            uri(endpoints.xsts, "/xsts/authorize"),
            JsonObject(
                mapOf(
                    "Properties" to JsonObject(
                        mapOf("SandboxId" to JsonPrimitive("RETAIL"), "UserTokens" to JsonArray(listOf(JsonPrimitive(xbl.first)))),
                    ),
                    "RelyingParty" to JsonPrimitive("rp://api.minecraftservices.com/"),
                    "TokenType" to JsonPrimitive("JWT"),
                ),
            ),
        )
        if (answer.status != 200) throw AccountException(xstsRefusal(answer.body))
        return tokenAndHash(answer.body, "XSTS")
    }

    private fun xstsRefusal(body: JsonObject): String = when (AuthJson.long(body, "XErr")) {
        NO_XBOX_ACCOUNT -> "this Microsoft account has no Xbox account; create one at xbox.com first"
        CHILD_ACCOUNT -> "this is a child account; an adult must add it to a Microsoft family first"
        null -> "XSTS refused the sign-in"
        else -> "XSTS refused the sign-in (XErr ${AuthJson.long(body, "XErr")})"
    }

    private fun tokenAndHash(body: JsonObject, what: String): Pair<String, String> {
        val token = AuthJson.required(body, "Token", what)
        val claim = AuthJson.array(AuthJson.obj(body, "DisplayClaims") ?: JsonObject(emptyMap()), "xui").firstOrNull() as? JsonObject
        val hash = claim?.let { AuthJson.string(it, "uhs") }?.takeIf { it.isNotEmpty() } ?: throw AccountException("$what answered without a user hash")
        return token to hash
    }

    private fun requireOwnership(access: Secret) {
        val answer = http.get(uri(endpoints.minecraftServices, "/entitlements/mcstore"), access)
        if (answer.status != 200) throw AccountException("Minecraft services could not check the licence (${answer.status})")
        val owns = AuthJson.array(answer.body, "items").mapNotNull { (it as? JsonObject)?.let { item -> AuthJson.string(item, "name") } }.any { it in OWNERSHIP_ITEMS }
        if (!owns) throw AccountException("this account does not own Minecraft: Java Edition")
    }

    private fun profile(access: Secret): Pair<UUID, String> {
        val answer = http.get(uri(endpoints.minecraftServices, "/minecraft/profile"), access)
        if (answer.status == 404) throw AccountException("this account has no Minecraft profile yet; create one at minecraft.net")
        if (answer.status != 200) throw AccountException("Minecraft services could not read the profile (${answer.status})")
        val id = AuthJson.required(answer.body, "id", "Minecraft services")
        val name = AuthJson.required(answer.body, "name", "Minecraft services")
        if (!UNDASHED.matches(id)) throw AccountException("Minecraft services answered with an unusable profile id")
        try {
            OfflineUuid.validate(name)
        } catch (_: Exception) {
            throw AccountException("Minecraft services answered with an unusable profile name")
        }
        return UUID.fromString("${id.substring(0, 8)}-${id.substring(8, 12)}-${id.substring(12, 16)}-${id.substring(16, 20)}-${id.substring(20)}") to name
    }

    private fun uri(base: URI, path: String): URI = URI(base.toString().trimEnd('/') + path)

    private companion object {
        const val DEFAULT_LIFETIME_SECONDS = 86400L
        const val NO_XBOX_ACCOUNT = 2148916233L
        const val CHILD_ACCOUNT = 2148916238L
        val OWNERSHIP_ITEMS = setOf("game_minecraft", "product_minecraft")
        val UNDASHED = Regex("[0-9a-fA-F]{32}")
    }
}
