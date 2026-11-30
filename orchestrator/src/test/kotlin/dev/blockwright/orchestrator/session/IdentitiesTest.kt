package dev.blockwright.orchestrator.session

import dev.blockwright.launcher.account.AccountException
import dev.blockwright.launcher.account.AccountRecord
import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.launcher.launch.OfflineUuid
import dev.blockwright.launcher.launch.OnlineAccess
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class IdentitiesTest {
    private val notch = AccountRecord("069a79f4-44e9-4726-a5be-fca90e38aaf5", "Notch", "client")

    private val source = object : AccountSource {
        override fun list() = listOf(notch)

        override fun access(ref: String): OnlineAccess = throw AccountException("not used")
    }

    private fun pool(identities: Identities, name: String = "bot", host: String = "mc.example", port: Int = 25565) =
        identities.reserve(host, port, IdentityRequest.OfflinePool(name))

    @Test
    fun aPoolCountsUpFromOneAndTheUuidIsTheOfflineOne() {
        val identities = Identities()

        val names = (1..100).map { pool(identities).identity }

        assertEquals((1..100).map { "bot$it" }, names.map { it.name })
        assertEquals(100, names.map { it.uuid }.toSet().size)
        assertEquals(OfflineUuid.of("bot7"), names[6].uuid)
        assertTrue(names.all { it.type == IdentityType.OFFLINE && it.pool == "bot" })
    }

    @Test
    fun aFreshServiceHandsOutTheSameNamesAndReleasedNumbersAreNotReused() {
        val first = Identities()
        pool(first).release()
        assertEquals("bot2", pool(first).identity.name)

        assertEquals("bot1", pool(Identities()).identity.name)
    }

    @Test
    fun aLiveFixedNameOnTheSameServerIsRefusedButAnotherServerIsFine() {
        val identities = Identities()
        val held = identities.reserve("mc.example", 25565, IdentityRequest.OfflineName("Steve"))

        assertThrows<SessionException.IdentityInUse> { identities.reserve("MC.example", 25565, IdentityRequest.OfflineName("steve")) }
        identities.reserve("mc.example", 25566, IdentityRequest.OfflineName("Steve"))
        identities.reserve("other.example", 25565, IdentityRequest.OfflineName("Steve"))
        held.release()
        identities.reserve("mc.example", 25565, IdentityRequest.OfflineName("Steve"))
    }

    @Test
    fun aPoolSkipsNamesALiveSessionHolds() {
        val identities = Identities()
        identities.reserve("mc.example", 25565, IdentityRequest.OfflineName("bot1"))

        assertEquals("bot2", pool(identities).identity.name)
    }

    @Test
    fun releasingTwiceFreesTheNameOnlyOnce() {
        val identities = Identities()
        val first = identities.reserve("h", 25565, IdentityRequest.OfflineName("Steve"))
        first.release()
        val second = identities.reserve("h", 25565, IdentityRequest.OfflineName("Steve"))

        first.release()

        assertThrows<SessionException.IdentityInUse> { identities.reserve("h", 25565, IdentityRequest.OfflineName("Steve")) }
        second.release()
    }

    @Test
    fun hundredConcurrentCreatesGetDistinctNames() {
        val identities = Identities()
        val executor = Executors.newFixedThreadPool(16)
        try {
            val names = executor.invokeAll((1..100).map { Callable { pool(identities).identity.name } }).map { it.get() }

            assertEquals(100, names.toSet().size)
            assertEquals((1..100).map { "bot$it" }.toSet(), names.toSet())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun aPoolEndsWhereTheNameWouldBeLongerThanSixteen() {
        val identities = Identities()
        val prefix = "a".repeat(12)

        repeat(9999) { pool(identities, prefix) }

        val failure = assertThrows<SessionException.IdentityInUse> { pool(identities, prefix) }
        assertTrue(prefix in failure.message.orEmpty())
        assertEquals("a".repeat(12) + "1", pool(Identities(), prefix).identity.name)
    }

    @Test
    fun invalidNamesAndPoolsAreIllegalArguments() {
        val identities = Identities()

        for (name in listOf("ab", "a".repeat(17), "a b", "ééé")) {
            assertThrows<IllegalArgumentException> { identities.reserve("h", 25565, IdentityRequest.OfflineName(name)) }
        }
        for (bad in listOf("", "a".repeat(13), "bo t", "bot-")) {
            assertThrows<IllegalArgumentException> { pool(identities, bad) }
        }
    }

    @Test
    fun aMicrosoftIdentityTakesNameAndUuidFromTheStoredAccount() {
        val identities = Identities(source)

        val byName = identities.reserve("h", 25565, IdentityRequest.MicrosoftAccount("nOtCh")).identity
        val byUuid = identities.reserve("h2", 25565, IdentityRequest.MicrosoftAccount("069A79F444E94726A5BEFCA90E38AAF5")).identity

        assertEquals(SessionIdentity(IdentityType.MICROSOFT, "Notch", UUID.fromString(notch.uuid), account = "Notch"), byName)
        assertEquals(byName, byUuid)
    }

    @Test
    fun aSecondSessionOfTheSameAccountOnTheSameServerIsRefused() {
        val identities = Identities(source)
        identities.reserve("h", 25565, IdentityRequest.MicrosoftAccount("Notch"))

        assertThrows<SessionException.IdentityInUse> { identities.reserve("h", 25565, IdentityRequest.MicrosoftAccount("Notch")) }
    }

    @Test
    fun anUnknownAccountOrNoAccountsAtAllIsAnIllegalArgument() {
        assertThrows<IllegalArgumentException> { Identities(source).reserve("h", 25565, IdentityRequest.MicrosoftAccount("nobody")) }
        assertThrows<IllegalArgumentException> { Identities().reserve("h", 25565, IdentityRequest.MicrosoftAccount("Notch")) }
        val broken = object : AccountSource {
            override fun list(): List<AccountRecord> = throw AccountException("accounts.json is unreadable")

            override fun access(ref: String): OnlineAccess = throw AccountException("not used")
        }
        assertThrows<IllegalArgumentException> { Identities(broken).reserve("h", 25565, IdentityRequest.MicrosoftAccount("Notch")) }
    }
}
