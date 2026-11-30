package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.account.AccountRecord
import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.launcher.launch.OnlineAccess

/** Opens the user's accounts on first use, so an API that never sees a `microsoft` session never touches the account files or the secret store. */
internal class DeferredAccounts(open: () -> AccountSource) : AccountSource {
    private val source = lazy(open)

    override fun list(): List<AccountRecord> = source.value.list()

    override fun access(ref: String): OnlineAccess = source.value.access(ref)
}
