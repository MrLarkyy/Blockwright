package dev.blockwright.launcher.account

import kotlinx.serialization.Serializable

/** What `accounts.json` keeps of a signed-in account: nothing secret. */
@Serializable
data class AccountRecord(val uuid: String, val name: String, val clientId: String)
