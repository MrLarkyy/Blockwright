package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText

class AccountsTest {
    @TempDir lateinit var dir: Path

    private val server = FakeAuthServer()
    private val store = InMemorySecretStore()
    private var now = 1_000_000L
    private val key = SecretStore.refreshTokenKey(UUID.fromString(FakeAuthServer.PROFILE_UUID))

    @AfterEach
    fun stop() = server.close()

    private fun accounts(secrets: Lazy<SecretStore> = lazyOf(store)): Accounts {
        val http = AuthHttp(server.endpoints)
        return Accounts(AccountIndex(dir.resolve("accounts.json")), secrets, DeviceCodeLogin(http, server.endpoints, {}, { now }), MinecraftAuth(http, server.endpoints)) { now }
    }

    private fun signedIn(): Accounts = accounts().also { it.login(CLIENT) {} }

    @Test
    fun signingInStoresTheRefreshTokenInTheStoreAndOnlyNamesInTheIndex() {
        val record = accounts().login(CLIENT) {}

        assertEquals(AccountRecord(FakeAuthServer.PROFILE_UUID, "Steve_01", CLIENT), record)
        assertEquals("rt-2", store.values[key])
        val onDisk = Files.walk(dir).filter { Files.isRegularFile(it) }.map { it.readText() }.toList().joinToString()
        assertFalse("rt-2" in onDisk)
        assertFalse(FakeAuthServer.MSA_ACCESS in onDisk)
        assertFalse(FakeAuthServer.MINECRAFT_ACCESS in onDisk)
        assertEquals(listOf(record), accounts().list())
    }

    @Test
    fun theAccessTokenIsCachedUntilFiveMinutesBeforeItExpires() {
        val accounts = signedIn()

        assertEquals(FakeAuthServer.MINECRAFT_ACCESS, accounts.access("steve_01").token.reveal())
        now += 86_400_000L - 5 * 60_000L - 1
        accounts.access("Steve_01")
        assertEquals(0, server.refreshes.get())

        now += 2
        accounts.access(FakeAuthServer.PROFILE_ID)
        assertEquals(1, server.refreshes.get())
        assertEquals(FakeAuthServer.PROFILE_UUID, accounts.access("steve_01").uuid.toString())
    }

    @Test
    fun aRotatedRefreshTokenIsStoredBeforeTheAccessTokenIsUsed() {
        val accounts = signedIn()
        now += 86_400_000L
        server.xsts = FakeAuthServer.Reply(500, "{}")

        assertThrows<AccountException> { accounts.access("Steve_01") }

        assertEquals("rt-3", store.values[key])
        assertTrue(server.requests.any { it.body.contains("refresh_token=rt-2") })
    }

    @Test
    fun concurrentRequestsRefreshOnce() {
        signedIn()
        val fresh = accounts()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        try {
            val results = (1..8).map { pool.submit<String> { start.await(); fresh.access("Steve_01").token.reveal() } }
            start.countDown()
            results.forEach { assertEquals(FakeAuthServer.MINECRAFT_ACCESS, it.get(30, TimeUnit.SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
        assertEquals(1, server.refreshes.get())
    }

    @Test
    fun aRevokedAccountSaysSoWithoutTheResponse() {
        val accounts = signedIn()
        now += 86_400_000L
        server.refreshReply = { FakeAuthServer.Reply(400, """{"error":"invalid_grant","error_description":"body-canary rt-2"}""") }

        val message = assertThrows<AccountException> { accounts.access("Steve_01") }.message!!

        assertEquals("the account's sign-in expired or was revoked; sign in again", message)
    }

    @Test
    fun anAccountWithoutAStoredSignInIsExplained() {
        val accounts = signedIn()
        store.values.clear()
        now += 86_400_000L
        assertTrue("no stored sign-in for Steve_01" in assertThrows<AccountException> { accounts.access("Steve_01") }.message!!)
    }

    @Test
    fun removeDeletesTheSecretAndTheIndexEntry() {
        val accounts = signedIn()
        accounts.remove("STEVE_01")
        assertTrue(store.values.isEmpty())
        assertTrue(accounts.list().isEmpty())
        assertTrue("no account 'Steve_01'" in assertThrows<AccountException> { accounts.access("Steve_01") }.message!!)
    }

    @Test
    fun aRefusedSecretDeletionKeepsTheIndexEntry() {
        val refusing = SecretToolStore { command, _ -> ProcessRunner.Result(if (command[1] == "clear") 1 else 0, "") }
        val accounts = accounts(lazyOf(refusing))
        accounts.login(CLIENT) {}

        assertThrows<AccountException> { accounts.remove("Steve_01") }
        assertEquals(1, accounts.list().size)
    }

    @Test
    fun aControlCharacterInAnUnknownReferenceIsNotEchoed() {
        val message = assertThrows<AccountException> { accounts().access("a\u001b[31mb") }.message!!
        assertFalse(message.any { it.isISOControl() })
    }

    @Test
    fun withoutASecretStoreSigningInFailsClearlyAndWritesNothing() {
        val missing = lazy<SecretStore> { throw AccountException("no secret store available") }
        val accounts = accounts(missing)

        assertEquals("no secret store available", assertThrows<AccountException> { accounts.login(CLIENT) {} }.message)

        assertTrue(accounts.list().isEmpty())
        assertTrue(Files.list(dir).use { it.toList() }.isEmpty())
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun noTypeThatHoldsATokenShowsItInToString() {
        val accounts = signedIn()
        val online = accounts.access("Steve_01")
        val shown = listOf(online, online.token, Secret("x")).joinToString { it.toString() }
        assertFalse(FakeAuthServer.MINECRAFT_ACCESS in shown)
        assertEquals("***", online.token.toString())
    }

    private companion object {
        const val CLIENT = "00000000-1111-2222-3333-444444444444"
    }
}
