package dev.blockwright.launcher.account

/** What the user does to sign in: open [verificationUri] and type [userCode] within [expiresInSeconds]. */
data class DeviceCodePrompt(val userCode: String, val verificationUri: String, val expiresInSeconds: Long)
