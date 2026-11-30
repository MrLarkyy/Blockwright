package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.OnlineAccess

/** What a session layer needs of the stored accounts; [Accounts] is the real one, tests bring their own. */
interface AccountSource {
    fun list(): List<AccountRecord>

    /** A fresh access for the account [ref] (profile name in any case, or UUID). */
    fun access(ref: String): OnlineAccess
}
