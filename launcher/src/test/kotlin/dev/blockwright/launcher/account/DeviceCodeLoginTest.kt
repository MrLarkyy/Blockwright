package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DeviceCodeLoginTest {
    private val server = FakeAuthServer()
    private val pauses = mutableListOf<Long>()
    private var now = 0L
    private val login = DeviceCodeLogin(AuthHttp(server.endpoints), server.endpoints, { pauses += it; now += it }, { now })
    private val prompts = mutableListOf<DeviceCodePrompt>()

    @AfterEach
    fun stop() = server.close()

    private fun reply(status: Int, body: String) = FakeAuthServer.Reply(status, body)

    private fun pending() = reply(400, """{"error":"authorization_pending","error_description":"body-canary"}""")

    private fun signIn() = login.login(CLIENT) { prompts += it }

    @Test
    fun theUserSeesTheCodeAndPollingEndsWithTheTokens() {
        server.tokenReplies += listOf(pending(), pending())

        val tokens = signIn()

        assertEquals(listOf(DeviceCodePrompt("ABCD-1234", "https://www.microsoft.com/link", 900)), prompts)
        assertEquals(listOf(1000L, 1000L, 1000L), pauses)
        assertEquals(FakeAuthServer.MSA_ACCESS, tokens.access.reveal())
        assertEquals("rt-2", tokens.refresh?.reveal())
        assertTrue(server.requests.first().body.contains("client_id=$CLIENT"))
    }

    @Test
    fun slowDownLengthensTheInterval() {
        server.tokenReplies += listOf(reply(400, """{"error":"slow_down"}"""))
        signIn()
        assertEquals(listOf(1000L, 6000L), pauses)
    }

    @Test
    fun anExpiredCodeIsReported() {
        server.tokenReplies += reply(400, """{"error":"expired_token"}""")
        assertEquals("the sign-in code expired; start again", assertThrows<AccountException> { signIn() }.message)
    }

    @Test
    fun aDeclinedSignInIsReported() {
        server.tokenReplies += reply(400, """{"error":"authorization_declined"}""")
        assertEquals("the sign-in was declined", assertThrows<AccountException> { signIn() }.message)
        server.tokenReplies += reply(400, """{"error":"access_denied"}""")
        assertEquals("the sign-in was declined", assertThrows<AccountException> { signIn() }.message)
    }

    @Test
    fun pollingStopsWhenTheCodeLifetimeIsOver() {
        server.deviceCode = reply(200, """{"device_code":"dc","user_code":"X","verification_uri":"https://www.microsoft.com/link","expires_in":3,"interval":1}""")
        repeat(10) { server.tokenReplies += pending() }
        assertEquals("the sign-in code expired; start again", assertThrows<AccountException> { signIn() }.message)
        assertEquals(3, pauses.size)
    }

    @Test
    fun anErrorTextThatIsNotAPlainCodeIsNeverShown() {
        server.tokenReplies += reply(400, """{"error":"bad thing: body-canary"}""")
        assertEquals("the sign-in failed", assertThrows<AccountException> { signIn() }.message)
        server.tokenReplies += reply(400, """{"error":"invalid_client","error_description":"body-canary"}""")
        assertEquals("the sign-in failed (invalid_client)", assertThrows<AccountException> { signIn() }.message)
    }

    @Test
    fun aVerificationAddressWithoutHttpsIsRefused() {
        server.deviceCode = reply(200, """{"device_code":"dc","user_code":"X","verification_uri":"http://phish.example","expires_in":900}""")
        assertThrows<AccountException> { signIn() }
        assertTrue(prompts.isEmpty())
    }

    @Test
    fun aMalformedClientIdNeverReachesTheService() {
        assertThrows<IllegalArgumentException> { login.login("x&y=z") {} }
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun refreshingSendsTheRefreshTokenInTheBodyAndReturnsTheRotatedOne() {
        val tokens = login.refresh(CLIENT, Secret("rt-old"))

        assertEquals("rt-2", tokens.refresh?.reveal())
        assertTrue("refresh_token=rt-old" in server.requests.single().body)
    }

    @Test
    fun aTokenAnswerWithoutARotatedRefreshTokenKeepsTheOldOne() {
        server.refreshReply = { reply(200, """{"access_token":"a","expires_in":60}""") }
        assertNull(login.refresh(CLIENT, Secret("rt-old")).refresh)
    }

    @Test
    fun aRevokedGrantSaysSoWithoutTheBody() {
        server.refreshReply = { reply(400, """{"error":"invalid_grant","error_description":"body-canary rt-old"}""") }
        val message = assertThrows<AccountException> { login.refresh(CLIENT, Secret("rt-old")) }.message!!
        assertEquals("the account's sign-in expired or was revoked; sign in again", message)
        assertFalse("canary" in message)
    }

    @Test
    fun theTokensNeverShowInToString() {
        assertEquals("MsaTokens(expiresIn=3600)", signIn().toString())
    }

    private companion object {
        const val CLIENT = "00000000-1111-2222-3333-444444444444"
    }
}
