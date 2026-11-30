package dev.blockwright.launcher.account

class InMemorySecretStoreTest : SecretStoreContract() {
    private val store = InMemorySecretStore()

    override fun store(): SecretStore = store
}
