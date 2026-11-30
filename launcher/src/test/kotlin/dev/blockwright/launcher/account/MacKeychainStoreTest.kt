package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.util.HexFormat

/** `security` is emulated: the store must hand the secret over on stdin as hex and never in an argument. */
class MacKeychainStoreTest : SecretStoreContract() {
    private val passwords = HashMap<String, ByteArray>()
    private val calls = mutableListOf<Pair<List<String>, String?>>()

    private val runner = ProcessRunner { command, stdin ->
        calls += command to stdin
        when (command[1]) {
            "-i" -> {
                val words = stdin!!.trim().split(" ")
                passwords[words[words.indexOf("-a") + 1]] = HexFormat.of().parseHex(words[words.indexOf("-X") + 1])
                ProcessRunner.Result(0, "")
            }
            "find-generic-password" -> passwords[command[command.indexOf("-a") + 1]]?.let { ProcessRunner.Result(0, String(it) + "\n") } ?: ProcessRunner.Result(44, "")
            else -> if (passwords.remove(command[command.indexOf("-a") + 1]) != null) ProcessRunner.Result(0, "") else ProcessRunner.Result(44, "")
        }
    }
    private val store = MacKeychainStore(runner)

    override fun store(): SecretStore = store

    @Test
    fun theSecretTravelsAsHexOnStdinAndNeverInAnArgument() {
        store.put(key, Secret(TOKEN))
        store.get(key)
        store.delete(key)

        assertTrue(calls.none { (command, _) -> command.any { TOKEN in it } })
        val (_, stdin) = calls.first { it.second != null }
        assertFalse(TOKEN in stdin!!)
        assertTrue(HexFormat.of().formatHex(TOKEN.toByteArray()) in stdin)
    }

    @Test
    fun aMissingSecurityToolIsAnAccountError() {
        val missing = MacKeychainStore { _, _ -> throw IOException("no such file") }
        assertThrows<AccountException> { missing.get(key) }
    }

    @Test
    fun aRefusedWriteDoesNotEchoTheSecret() {
        val refusing = MacKeychainStore { _, _ -> ProcessRunner.Result(1, TOKEN) }
        val error = assertThrows<AccountException> { refusing.put(key, Secret(TOKEN)) }
        assertFalse(TOKEN in error.message!!)
    }
}
