package dev.blockwright.launcher.account

/** Picks the store of this operating system. There is no plaintext fallback: without a store, signing in fails. */
object SecretStores {
    fun forPlatform(osName: String = System.getProperty("os.name"), runner: ProcessRunner = SystemProcessRunner): SecretStore {
        val os = osName.lowercase()
        return when {
            os.startsWith("windows") -> WindowsCredentialStore()
            os.startsWith("mac") -> MacKeychainStore(runner)
            os.contains("linux") -> linux(runner)
            else -> throw AccountException("no secret store available on this operating system")
        }
    }

    private fun linux(runner: ProcessRunner): SecretStore {
        val present = try {
            runner.run(listOf("secret-tool", "--version"), null)
            true
        } catch (_: java.io.IOException) {
            false
        }
        if (!present) throw AccountException("no secret store available: install secret-tool (libsecret) and a keyring")
        return SecretToolStore(runner)
    }
}
