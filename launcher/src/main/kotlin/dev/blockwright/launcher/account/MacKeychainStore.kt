package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import java.io.IOException
import java.util.HexFormat

/**
 * The login keychain through `security`. A secret is written with `security -i`, which reads its commands from stdin
 * (the password as hex), so it never appears in an argument; reading prints it on stdout.
 */
class MacKeychainStore(private val runner: ProcessRunner = SystemProcessRunner) : SecretStore {
    override fun put(key: String, secret: Secret) {
        val hex = HexFormat.of().formatHex(secret.reveal().toByteArray(Charsets.UTF_8))
        val command = "add-generic-password -U -s ${SecretStore.SERVICE} -a ${safe(key)} -X $hex\n"
        val result = run(listOf(SECURITY, "-i"), command)
        if (result.exitCode != 0) throw AccountException("the macOS keychain refused to store the sign-in")
    }

    override fun get(key: String): Secret? {
        val result = run(listOf(SECURITY, "find-generic-password", "-s", SecretStore.SERVICE, "-a", safe(key), "-w"), null)
        return when (result.exitCode) {
            0 -> Secret(result.stdout.trimEnd('\n', '\r'))
            NOT_FOUND -> null
            else -> throw AccountException("the macOS keychain could not be read")
        }
    }

    override fun delete(key: String) {
        val result = run(listOf(SECURITY, "delete-generic-password", "-s", SecretStore.SERVICE, "-a", safe(key)), null)
        if (result.exitCode != 0 && result.exitCode != NOT_FOUND) throw AccountException("the macOS keychain could not remove the sign-in")
    }

    private fun run(command: List<String>, stdin: String?): ProcessRunner.Result = try {
        runner.run(command, stdin)
    } catch (e: IOException) {
        throw AccountException("the macOS keychain is not available (no `security` tool)", e)
    }

    private fun safe(key: String): String = key.also { require(KEY.matches(it)) { "invalid secret key" } }

    private companion object {
        const val SECURITY = "security"
        const val NOT_FOUND = 44
        val KEY = Regex("[A-Za-z0-9/_.-]{1,100}")
    }
}
