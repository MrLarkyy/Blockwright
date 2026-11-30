package dev.blockwright.launcher.account

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS

/** The real Credential Manager of the user running the test; each test cleans its own key. */
@Tag("integration")
@EnabledOnOs(OS.WINDOWS)
class WindowsCredentialStoreTest : SecretStoreContract() {
    private val store by lazy { WindowsCredentialStore() }

    override fun store(): SecretStore = store
}
