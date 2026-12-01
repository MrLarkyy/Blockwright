package dev.blockwright.agent.pack

import java.net.URI
import java.net.URISyntaxException

/** The URL rules of vanilla's `parseResourcePackUrl` (http and https only) and the credential stripping for events. */
object PackUrls {
    private val USERINFO = Regex("^([A-Za-z][A-Za-z0-9+.-]*://)[^/?#]*@")
    private val SCHEMES = setOf("http", "https")

    fun isFetchable(url: String): Boolean = try {
        val uri = URI(url)
        uri.scheme?.lowercase() in SCHEMES && !uri.host.isNullOrEmpty()
    } catch (_: URISyntaxException) {
        false
    }

    /** The URL without `user:password@`: a server may put credentials in it, and the event reaches every API client. */
    fun withoutUserInfo(url: String): String = USERINFO.replace(url, "$1")
}
