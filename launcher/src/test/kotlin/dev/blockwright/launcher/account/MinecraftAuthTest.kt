package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MinecraftAuthTest {
    private val server = FakeAuthServer()
    private val auth = MinecraftAuth(AuthHttp(server.endpoints), server.endpoints)

    @AfterEach
    fun stop() = server.close()

    private fun authenticate() = auth.authenticate(Secret("msa-token"))

    private fun fail(status: Int, body: String) = FakeAuthServer.Reply(status, body)

    @Test
    fun theChainEndsInTheProfile() {
        val session = authenticate()

        assertEquals("Steve_01", session.name)
        assertEquals(FakeAuthServer.PROFILE_UUID, session.uuid.toString())
        assertEquals(FakeAuthServer.MINECRAFT_ACCESS, session.accessToken.reveal())
        assertEquals(86400, session.expiresInSeconds)
        assertEquals(
            listOf("/xbl/user/authenticate", "/xsts/xsts/authorize", "/mc/authentication/login_with_xbox", "/mc/entitlements/mcstore", "/mc/minecraft/profile"),
            server.requests.map { it.path },
        )
        assertTrue("d=msa-token" in server.requests[0].body)
        assertTrue("XBL3.0 x=uhs-1;xsts-token" in server.requests[2].body)
        assertEquals("Bearer ${FakeAuthServer.MINECRAFT_ACCESS}", server.requests[4].authorization)
    }

    @Test
    fun anAccountWithoutAnXboxAccountIsExplained() {
        server.xsts = fail(401, """{"XErr":2148916233,"Message":"body-canary"}""")
        val message = assertThrows<AccountException> { authenticate() }.message!!
        assertTrue("no Xbox account" in message, message)
        assertFalse("canary" in message)
    }

    @Test
    fun aChildAccountIsExplained() {
        server.xsts = fail(401, """{"XErr":2148916238}""")
        assertTrue("child account" in assertThrows<AccountException> { authenticate() }.message!!)
    }

    @Test
    fun anUnknownXboxErrorShowsOnlyItsNumber() {
        server.xsts = fail(401, """{"XErr":2148916235,"Redirect":"https://body-canary"}""")
        assertEquals("XSTS refused the sign-in (XErr 2148916235)", assertThrows<AccountException> { authenticate() }.message)
    }

    @Test
    fun anAccountThatDoesNotOwnTheGameIsRefused() {
        server.entitlements = FakeAuthServer.Reply(200, """{"items":[]}""")
        assertEquals("this account does not own Minecraft: Java Edition", assertThrows<AccountException> { authenticate() }.message)
    }

    @Test
    fun aMissingProfileIsExplained() {
        server.profile = fail(404, """{"error":"NOT_FOUND"}""")
        assertTrue("no Minecraft profile" in assertThrows<AccountException> { authenticate() }.message!!)
    }

    @Test
    fun aProfileNameThatCouldBreakACommandLineIsRefused() {
        server.profile = FakeAuthServer.Reply(200, """{"id":"${FakeAuthServer.PROFILE_ID}","name":"bad name -x"}""")
        assertEquals("Minecraft services answered with an unusable profile name", assertThrows<AccountException> { authenticate() }.message)
    }

    @Test
    fun aRefusalByMinecraftServicesCarriesOnlyTheStatus() {
        server.login = fail(403, """{"errorMessage":"body-canary msa-token"}""")
        assertEquals("Minecraft services refused the sign-in (403)", assertThrows<AccountException> { authenticate() }.message)
    }

    @Test
    fun theSessionNeverShowsItsToken() {
        assertFalse(FakeAuthServer.MINECRAFT_ACCESS in authenticate().toString())
    }
}
