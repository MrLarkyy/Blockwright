package dev.blockwright.cli

import dev.blockwright.launcher.account.AccountException
import dev.blockwright.launcher.account.Accounts
import java.io.PrintStream

/**
 * `blockwright account login [--client-id ID] | list | remove REF`: the Microsoft accounts sessions can sign in with.
 * The device code and its URL go to stderr, results to stdout; no token is ever printed. [accounts] is opened only when
 * a subcommand needs it, so usage errors never touch the account files or the secret store.
 */
class AccountCommand(
    private val accounts: () -> Accounts,
    private val env: Map<String, String>,
    private val out: PrintStream,
    private val err: PrintStream,
) {
    fun run(args: List<String>): Int {
        return try {
            when (args.firstOrNull()) {
                "login" -> login(args.drop(1))
                "list" -> list(args.drop(1))
                "remove" -> remove(args.drop(1))
                else -> throw UsageException("account needs login, list or remove")
            }
        } catch (e: UsageException) {
            err.println("blockwright: ${e.message}")
            err.println(BlockwrightCli.USAGE)
            BlockwrightCli.EXIT_USAGE
        } catch (e: AccountException) {
            err.println("blockwright: ${e.message}")
            BlockwrightCli.EXIT_STARTUP_FAILURE
        }
    }

    private fun login(args: List<String>): Int {
        val clientId = clientId(args)
        val record = accounts().login(clientId) { prompt ->
            err.println("blockwright: open ${prompt.verificationUri} and enter the code ${prompt.userCode} (valid for ${prompt.expiresInSeconds / SECONDS_PER_MINUTE} minutes)")
        }
        out.println("signed in ${record.name} ${record.uuid}")
        return BlockwrightCli.EXIT_OK
    }

    private fun list(args: List<String>): Int {
        if (args.isNotEmpty()) throw UsageException("account list takes no arguments")
        accounts().list().forEach { out.println("${it.name} ${it.uuid}") }
        return BlockwrightCli.EXIT_OK
    }

    private fun remove(args: List<String>): Int {
        val ref = args.singleOrNull() ?: throw UsageException("account remove needs one account name or UUID")
        accounts().remove(ref)
        out.println("removed")
        return BlockwrightCli.EXIT_OK
    }

    private fun clientId(args: List<String>): String {
        val fromFlag = when {
            args.isEmpty() -> null
            args.size == 2 && args[0] == "--client-id" -> args[1]
            else -> throw UsageException("account login takes only --client-id ID")
        }
        val id = (fromFlag ?: env[CLIENT_ID_ENV])?.trim().orEmpty()
        if (id.isEmpty()) throw UsageException("account login needs the id of your Microsoft app: --client-id or $CLIENT_ID_ENV")
        if (!CLIENT_ID.matches(id)) throw UsageException("the client id may only hold letters, digits and dashes")
        return id
    }

    companion object {
        const val CLIENT_ID_ENV = "BLOCKWRIGHT_MSA_CLIENT_ID"
        private const val SECONDS_PER_MINUTE = 60
        private val CLIENT_ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}
