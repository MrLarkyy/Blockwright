package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import kotlinx.serialization.json.JsonObject
import java.net.URI

/**
 * The Microsoft device-code flow of a public client the user registered: asks for a code, shows it through `prompt`
 * and polls until the user signs in; also trades a refresh token for new tokens. [pause] and [nowMillis] are seams
 * for tests.
 */
class DeviceCodeLogin(
    private val http: AuthHttp,
    private val endpoints: AuthEndpoints = AuthEndpoints.DEFAULT,
    private val pause: (Long) -> Unit = Thread::sleep,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun login(clientId: String, prompt: (DeviceCodePrompt) -> Unit): MsaTokens {
        requireClientId(clientId)
        val start = http.postForm(path("devicecode"), mapOf("client_id" to clientId, "scope" to SCOPE))
        if (start.status != 200) throw AccountException("Microsoft refused the sign-in request${suffix(start.body)}")
        val deviceCode = AuthJson.required(start.body, "device_code", "Microsoft")
        val userCode = AuthJson.required(start.body, "user_code", "Microsoft")
        val uri = AuthJson.required(start.body, "verification_uri", "Microsoft")
        if (!uri.startsWith("https://")) throw AccountException("Microsoft answered with an unusable sign-in address")
        val lifetime = AuthJson.long(start.body, "expires_in") ?: DEFAULT_LIFETIME_SECONDS
        var interval = (AuthJson.long(start.body, "interval") ?: DEFAULT_INTERVAL_SECONDS).coerceIn(1, MAX_INTERVAL_SECONDS)
        prompt(DeviceCodePrompt(clean(userCode), clean(uri), lifetime))
        val deadline = nowMillis() + lifetime * MILLIS
        while (nowMillis() < deadline) {
            pause(interval * MILLIS)
            val answer = http.postForm(
                path("token"),
                mapOf("grant_type" to DEVICE_GRANT, "client_id" to clientId, "device_code" to deviceCode),
            )
            if (answer.status == 200) return tokens(answer.body)
            when (val error = AuthJson.errorCode(answer.body)) {
                "authorization_pending" -> Unit
                "slow_down" -> interval = (interval + SLOW_DOWN_SECONDS).coerceAtMost(MAX_INTERVAL_SECONDS)
                "expired_token" -> throw AccountException("the sign-in code expired; start again")
                "access_denied", "authorization_declined" -> throw AccountException("the sign-in was declined")
                else -> throw AccountException("the sign-in failed${error?.let { " ($it)" }.orEmpty()}")
            }
        }
        throw AccountException("the sign-in code expired; start again")
    }

    fun refresh(clientId: String, refreshToken: Secret): MsaTokens {
        requireClientId(clientId)
        val answer = http.postForm(
            path("token"),
            mapOf("grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to refreshToken.reveal(), "scope" to SCOPE),
        )
        if (answer.status == 200) return tokens(answer.body)
        throw when (AuthJson.errorCode(answer.body)) {
            "invalid_grant", "interaction_required" -> AccountException("the account's sign-in expired or was revoked; sign in again")
            else -> AccountException("Microsoft refused to renew the sign-in${suffix(answer.body)}")
        }
    }

    private fun tokens(body: JsonObject): MsaTokens {
        val access = AuthJson.required(body, "access_token", "Microsoft")
        return MsaTokens(
            Secret(access),
            AuthJson.string(body, "refresh_token")?.takeIf { it.isNotEmpty() }?.let(::Secret),
            AuthJson.long(body, "expires_in") ?: DEFAULT_LIFETIME_SECONDS,
        )
    }

    private fun path(name: String): URI = URI(endpoints.microsoft.toString().trimEnd('/') + "/" + name)

    private fun suffix(body: JsonObject): String = AuthJson.errorCode(body)?.let { " ($it)" }.orEmpty()

    private fun clean(text: String): String = text.filterNot { it.isISOControl() }.take(MAX_SHOWN)

    private fun requireClientId(clientId: String) = require(CLIENT_ID.matches(clientId)) { "invalid client id" }

    companion object {
        const val SCOPE = "XboxLive.signin offline_access"
        private const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        private const val MILLIS = 1000L
        private const val DEFAULT_LIFETIME_SECONDS = 900L
        private const val DEFAULT_INTERVAL_SECONDS = 5L
        private const val MAX_INTERVAL_SECONDS = 60L
        private const val SLOW_DOWN_SECONDS = 5L
        private const val MAX_SHOWN = 200
        private val CLIENT_ID = Regex("[A-Za-z0-9-]{8,64}")
    }
}
