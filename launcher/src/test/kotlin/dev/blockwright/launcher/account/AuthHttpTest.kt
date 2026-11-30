package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.URI
import java.time.Duration

class AuthHttpTest {
    private val server = FakeAuthServer()
    private val http = AuthHttp(server.endpoints)

    @AfterEach
    fun stop() = server.close()

    @Test
    fun aRedirectIsNotFollowed() {
        val response = http.postForm(server.base("/redirect"), mapOf("a" to "b"))
        assertEquals(302, response.status)
        assertTrue(server.requests.none { it.path == "/elsewhere" })
    }

    @Test
    fun onlyTheConfiguredHostsAreContacted() {
        val error = assertThrows<AccountException> { http.postForm(URI("https://example.org/token"), emptyMap()) }
        assertEquals("refused to contact example.org", error.message)
    }

    @Test
    fun aBearerTokenGoesOnlyInTheAuthorizationHeader() {
        http.get(server.base("/mc/minecraft/profile"), Secret("bearer-canary"))
        assertEquals("Bearer bearer-canary", server.requests.single().authorization)
        assertFalse("bearer-canary" in server.requests.single().body)
    }

    @Test
    fun aTooLargeAnswerIsRefusedWithoutItsContent() {
        server.profile = FakeAuthServer.Reply(200, "{\"pad\":\"" + "p".repeat(70_000) + "\"}")
        val error = assertThrows<AccountException> { http.get(server.base("/mc/minecraft/profile"), Secret("t")) }
        assertEquals("127.0.0.1 answered with too much data", error.message)
    }

    @Test
    fun aBodyThatStallsAfterTheHeadersEndsAtTheDeadline() {
        val quick = AuthHttp(server.endpoints, Duration.ofMillis(700))
        val started = System.nanoTime()
        val error = assertThrows<AccountException> { quick.get(server.base("/stall"), Secret("t")) }
        assertEquals("could not reach 127.0.0.1", error.message)
        assertTrue(Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(2))
    }

    @Test
    fun anUnreachableServiceNamesOnlyTheHost() {
        val closed = FakeAuthServer()
        val unreachable = AuthHttp(closed.endpoints)
        val url = closed.base("/msa/token")
        closed.close()
        val error = assertThrows<AccountException> { unreachable.postForm(url, mapOf("refresh_token" to "refresh-canary")) }
        assertEquals("could not reach 127.0.0.1", error.message)
    }

    @Test
    fun anAnswerThatIsNotAJsonObjectIsEmpty() {
        server.profile = FakeAuthServer.Reply(500, "<html>refresh-canary</html>")
        val response = http.get(server.base("/mc/minecraft/profile"), Secret("t"))
        assertEquals(500, response.status)
        assertTrue(response.body.isEmpty())
    }

    @Test
    fun theDefaultEndpointsAreTheFourHostsAndNothingElseIsAccepted() {
        assertEquals(
            setOf("login.microsoftonline.com", "user.auth.xboxlive.com", "xsts.auth.xboxlive.com", "api.minecraftservices.com"),
            with(AuthEndpoints.DEFAULT) { setOf(microsoft, xboxLive, xsts, minecraftServices).map { it.host }.toSet() },
        )
        assertThrows<IllegalArgumentException> {
            AuthEndpoints(URI("https://evil.example/x"), URI("https://user.auth.xboxlive.com"), URI("https://xsts.auth.xboxlive.com"), URI("https://api.minecraftservices.com"))
        }
        assertThrows<IllegalArgumentException> {
            AuthEndpoints(URI("http://login.microsoftonline.com"), URI("https://user.auth.xboxlive.com"), URI("https://xsts.auth.xboxlive.com"), URI("https://api.minecraftservices.com"))
        }
    }
}
