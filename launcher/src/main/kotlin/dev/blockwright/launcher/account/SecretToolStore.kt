package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import java.io.IOException

/** The Secret Service (GNOME Keyring, KWallet) through `secret-tool`; a secret goes in through stdin, never an argument. */
class SecretToolStore(private val runner: ProcessRunner = SystemProcessRunner) : SecretStore {
    override fun put(key: String, secret: Secret) {
        val result = run(listOf(TOOL, "store", "--label=Blockwright", "service", SecretStore.SERVICE, "account", safe(key)), secret.reveal())
        if (result.exitCode != 0) throw AccountException("the Secret Service refused to store the sign-in")
    }

    override fun get(key: String): Secret? {
        val result = run(listOf(TOOL, "lookup", "service", SecretStore.SERVICE, "account", safe(key)), null)
        if (result.exitCode != 0 || result.stdout.isEmpty()) return null
        return Secret(result.stdout.trimEnd('\n', '\r'))
    }

    override fun delete(key: String) {
        val result = run(listOf(TOOL, "clear", "service", SecretStore.SERVICE, "account", safe(key)), null)
        if (result.exitCode != 0) throw AccountException("the Secret Service refused to remove the sign-in")
    }

    private fun run(command: List<String>, stdin: String?): ProcessRunner.Result = try {
        runner.run(command, stdin)
    } catch (e: IOException) {
        throw AccountException("no secret store available: install secret-tool (libsecret) and a keyring", e)
    }

    private fun safe(key: String): String = key.also { require(KEY.matches(it)) { "invalid secret key" } }

    private companion object {
        const val TOOL = "secret-tool"
        val KEY = Regex("[A-Za-z0-9/_.-]{1,100}")
    }
}
