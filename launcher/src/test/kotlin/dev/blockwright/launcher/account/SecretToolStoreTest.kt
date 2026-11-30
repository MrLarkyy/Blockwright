package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException

/** `secret-tool` is emulated: the secret goes in on stdin of `store`, never in an argument. */
class SecretToolStoreTest : SecretStoreContract() {
    private val secrets = HashMap<String, String>()
    private val calls = mutableListOf<Pair<List<String>, String?>>()

    private val runner = ProcessRunner { command, stdin ->
        calls += command to stdin
        val account = command[command.indexOf("account") + 1]
        when (command[1]) {
            "store" -> { secrets[account] = stdin!!; ProcessRunner.Result(0, "") }
            "lookup" -> secrets[account]?.let { ProcessRunner.Result(0, it) } ?: ProcessRunner.Result(1, "")
            else -> { secrets.remove(account); ProcessRunner.Result(0, "") }
        }
    }
    private val store = SecretToolStore(runner)

    override fun store(): SecretStore = store

    @Test
    fun theSecretIsOnStdinOnly() {
        store.put(key, Secret(TOKEN))

        val (command, stdin) = calls.single()
        assertEquals(TOKEN, stdin)
        assertTrue(command.none { TOKEN in it })
    }

    @Test
    fun aRefusedDeletionIsReported() {
        val refusing = SecretToolStore { _, _ -> ProcessRunner.Result(1, "") }
        val error = assertThrows<AccountException> { refusing.delete(key) }
        assertEquals("the Secret Service refused to remove the sign-in", error.message)
    }

    @Test
    fun withoutTheToolThereIsNoStoreAndNothingIsWritten() {
        val missing = SecretToolStore { _, _ -> throw IOException("no such file") }
        val error = assertThrows<AccountException> { missing.put(key, Secret(TOKEN)) }
        assertTrue("no secret store available" in error.message!!)
    }

    @Test
    fun theLinuxStoreIsRefusedWhenSecretToolIsMissing() {
        assertThrows<AccountException> { SecretStores.forPlatform("Linux") { _, _ -> throw IOException("missing") } }
        assertThrows<AccountException> { SecretStores.forPlatform("Plan9") }
    }
}
