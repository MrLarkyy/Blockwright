package dev.blockwright.cli

/** The command line or its environment is wrong; maps to exit code 2. */
class UsageException(message: String) : Exception(message)
