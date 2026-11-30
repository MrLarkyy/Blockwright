package dev.blockwright.cli

import dev.blockwright.launcher.account.AccountException
import dev.blockwright.launcher.account.AccountIndex
import dev.blockwright.launcher.account.AccountRecord
import dev.blockwright.launcher.account.Accounts
import dev.blockwright.launcher.account.AuthHttp
import dev.blockwright.launcher.account.DeviceCodeLogin
import dev.blockwright.launcher.account.MinecraftAuth
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.PrintStream
import java.nio.file.Path

class AccountCommandTest {
    @TempDir lateinit var dir: Path

    private val stdout = ByteArrayOutputStream()
    private val stderr = ByteArrayOutputStream()
    private var opened = 0
    private val uuid = "069a79f4-44e9-4726-a5be-fca90e38aaf5"

    private fun accounts(): Accounts {
        opened++
        val http = AuthHttp()
        val index = AccountIndex(dir.resolve("accounts.json"))
        index.put(AccountRecord(uuid, "Notch", "00000000-aaaa-bbbb-cccc-000000000001"))
        return Accounts(index, lazy { throw AccountException("no secret store available") }, DeviceCodeLogin(http), MinecraftAuth(http))
    }

    private fun run(vararg args: String, env: Map<String, String> = emptyMap()): Int =
        AccountCommand(::accounts, env, PrintStream(stdout, true), PrintStream(stderr, true)).run(args.toList())

    @Test
    fun loginWithoutAClientIdIsAUsageErrorThatOpensNothing() {
        assertEquals(BlockwrightCli.EXIT_USAGE, run("login"))

        assertEquals(0, opened)
        assertTrue(AccountCommand.CLIENT_ID_ENV in stderr.toString())
    }

    @Test
    fun loginTakesTheClientIdFromTheFlagOrTheEnvironmentAndReportsAMissingStore() {
        assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, run("login", "--client-id", "0123abcd-0123"))
        assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, run("login", env = mapOf(AccountCommand.CLIENT_ID_ENV to "0123abcd-0123")))

        assertEquals(2, opened)
        assertEquals(2, stderr.toString().lines().count { "no secret store available" in it })
        assertEquals(0, stdout.size())
    }

    @Test
    fun aClientIdWithOddCharactersIsRefused() {
        assertEquals(BlockwrightCli.EXIT_USAGE, run("login", "--client-id", "a b"))
        assertEquals(BlockwrightCli.EXIT_USAGE, run("login", "--client-id"))
        assertEquals(0, opened)
    }

    @Test
    fun listShowsNamesAndUuidsOnly() {
        assertEquals(BlockwrightCli.EXIT_OK, run("list"))

        assertEquals("Notch $uuid", stdout.toString().trim())
        assertFalse("00000000-aaaa" in stdout.toString())
    }

    @Test
    fun removingAnUnknownAccountFailsWithOneLine() {
        assertEquals(BlockwrightCli.EXIT_STARTUP_FAILURE, run("remove", "nobody"))

        assertEquals(1, stderr.toString().lines().count { it.isNotBlank() })
        assertTrue("nobody" in stderr.toString())
    }

    @Test
    fun removeNeedsOneReferenceAndUnknownSubcommandsAreUsageErrors() {
        assertEquals(BlockwrightCli.EXIT_USAGE, run("remove"))
        assertEquals(BlockwrightCli.EXIT_USAGE, run("remove", "a", "b"))
        assertEquals(BlockwrightCli.EXIT_USAGE, run("list", "extra"))
        assertEquals(BlockwrightCli.EXIT_USAGE, run("frobnicate"))
        assertEquals(BlockwrightCli.EXIT_USAGE, run())
        assertEquals(0, opened)
    }

    @Test
    fun theCliDispatchesAccountToTheCommandAndWritesToItsStdout() {
        val cli = BlockwrightCli(emptyMap(), InputStream.nullInputStream(), stdout, PrintStream(stderr, true), ::accounts)

        assertEquals(BlockwrightCli.EXIT_OK, cli.run(listOf("account", "list")))

        assertEquals("Notch $uuid", stdout.toString().trim())
    }
}
