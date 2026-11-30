package dev.blockwright.serverrunner

/** How the server judged a console command: it ran and succeeded, it ran and reported failure, or it did not parse. */
enum class ConsoleStatus { OK, FAILED, INVALID }
