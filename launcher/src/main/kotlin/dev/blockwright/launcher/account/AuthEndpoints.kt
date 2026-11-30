package dev.blockwright.launcher.account

import dev.blockwright.protocol.LoopbackHosts
import java.net.URI

/**
 * The only services the sign-in talks to. The defaults are the four Microsoft and Mojang hosts over https; a test
 * replaces them with `http` URLs on this machine and nothing else is accepted.
 */
class AuthEndpoints(val microsoft: URI, val xboxLive: URI, val xsts: URI, val minecraftServices: URI) {
    init {
        check(microsoft, MICROSOFT_HOST)
        check(xboxLive, XBOX_HOST)
        check(xsts, XSTS_HOST)
        check(minecraftServices, MINECRAFT_HOST)
    }

    /** True when [uri] is on the scheme, host and port of one of the four endpoints. */
    fun permits(uri: URI): Boolean =
        listOf(microsoft, xboxLive, xsts, minecraftServices).any { it.scheme == uri.scheme && it.host == uri.host && it.port == uri.port }

    private fun check(uri: URI, host: String) {
        val expected = (uri.scheme == "https" && uri.host == host) || (uri.scheme == "http" && LoopbackHosts.isLoopback(uri.host))
        require(expected && uri.userInfo == null) { "$host endpoint must be https://$host or an http URL on this machine" }
    }

    companion object {
        const val MICROSOFT_HOST = "login.microsoftonline.com"
        const val XBOX_HOST = "user.auth.xboxlive.com"
        const val XSTS_HOST = "xsts.auth.xboxlive.com"
        const val MINECRAFT_HOST = "api.minecraftservices.com"

        val DEFAULT = AuthEndpoints(
            URI("https://$MICROSOFT_HOST/consumers/oauth2/v2.0"),
            URI("https://$XBOX_HOST"),
            URI("https://$XSTS_HOST"),
            URI("https://$MINECRAFT_HOST"),
        )
    }
}
