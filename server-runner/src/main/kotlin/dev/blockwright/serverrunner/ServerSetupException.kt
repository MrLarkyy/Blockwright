package dev.blockwright.serverrunner

/** A setup command did not succeed; [completed] holds the results up to and including [failed]. */
class ServerSetupException(val failed: ConsoleResult, val completed: List<ConsoleResult>) :
    ServerRunnerException("server setup stopped at \"${failed.command}\": ${failed.status} ${failed.output.take(200)}")
