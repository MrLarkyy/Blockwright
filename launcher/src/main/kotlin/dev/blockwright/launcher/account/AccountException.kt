package dev.blockwright.launcher.account

/** An account operation failed. The message never carries a token or a response body. */
class AccountException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
