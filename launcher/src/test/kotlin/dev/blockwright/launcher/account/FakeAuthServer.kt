package dev.blockwright.launcher.account

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** The four sign-in services on one loopback port (`/msa`, `/xbl`, `/xsts`, `/mc`); every answer can be replaced. */
class FakeAuthServer : AutoCloseable {
    class Reply(val status: Int, val body: String)

    class Recorded(val path: String, val body: String, val authorization: String?)

    val requests = CopyOnWriteArrayList<Recorded>()
    val refreshes = AtomicInteger()

    @Volatile var deviceCode = Reply(200, """{"device_code":"dc-1","user_code":"ABCD-1234","verification_uri":"https://www.microsoft.com/link","expires_in":900,"interval":1}""")
    val tokenReplies = java.util.concurrent.ConcurrentLinkedDeque<Reply>()
    @Volatile var refreshReply: () -> Reply = { rotated() }
    @Volatile var xbl = Reply(200, """{"Token":"xbl-token","DisplayClaims":{"xui":[{"uhs":"uhs-1"}]}}""")
    @Volatile var xsts = Reply(200, """{"Token":"xsts-token","DisplayClaims":{"xui":[{"uhs":"uhs-1"}]}}""")
    @Volatile var login = Reply(200, """{"access_token":"$MINECRAFT_ACCESS","expires_in":86400}""")
    @Volatile var entitlements = Reply(200, """{"items":[{"name":"game_minecraft"}]}""")
    @Volatile var profile = Reply(200, """{"id":"$PROFILE_ID","name":"Steve_01"}""")

    private val release = java.util.concurrent.CountDownLatch(1)
    private val generation =AtomicInteger(1)
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

    init {
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    val endpoints: AuthEndpoints get() = AuthEndpoints(base("/msa"), base("/xbl"), base("/xsts"), base("/mc"))

    fun base(path: String): URI = URI("http://127.0.0.1:${server.address.port}$path")

    fun rotated(): Reply = Reply(200, """{"access_token":"$MSA_ACCESS","refresh_token":"rt-${generation.incrementAndGet()}","expires_in":3600}""")

    private fun handle(exchange: HttpExchange) {
        val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
        val path = exchange.requestURI.path
        requests += Recorded(path, body, exchange.requestHeaders.getFirst("Authorization"))
        val reply = when (path) {
            "/msa/devicecode" -> deviceCode
            "/msa/token" -> if ("grant_type=refresh_token" in body) refreshReply().also { refreshes.incrementAndGet() } else tokenReplies.pollFirst() ?: rotated()
            "/xbl/user/authenticate" -> xbl
            "/xsts/xsts/authorize" -> xsts
            "/mc/authentication/login_with_xbox" -> login
            "/mc/entitlements/mcstore" -> entitlements
            "/mc/minecraft/profile" -> profile
            "/redirect" -> Reply(302, "")
            "/stall" -> {
                exchange.sendResponseHeaders(200, 100)
                exchange.responseBody.write('{'.code)
                exchange.responseBody.flush()
                release.await(30, java.util.concurrent.TimeUnit.SECONDS)
                exchange.close()
                return
            }
            else -> Reply(404, "{}")
        }
        val bytes = reply.body.toByteArray()
        if (path == "/redirect") exchange.responseHeaders.add("Location", "http://127.0.0.1:9/elsewhere")
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(reply.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
        exchange.close()
    }

    override fun close() {
        release.countDown()
        server.stop(0)
    }

    companion object {
        const val MSA_ACCESS = "msa-access-canary"
        const val MINECRAFT_ACCESS = "mc-access-canary"
        const val PROFILE_ID = "0123456789abcdef0123456789abcdef"
        const val PROFILE_UUID = "01234567-89ab-cdef-0123-456789abcdef"
    }
}
