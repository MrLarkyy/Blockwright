package dev.blockwright.serverrunner

import java.nio.file.Path

/**
 * A JVM that owns a started [FakePaperServer] until the test kills it without hooks. Arguments: a work directory and
 * `keep` or `discard`. Its run directory comes from the real [RunDirectory], so the test gives it its own temp folder.
 * Prints `server <pid> <runDir>` once the server is ready and exits on its own after two minutes.
 */
object RunnerParent {
    const val SERVER_LINE = "server "

    @JvmStatic
    fun main(args: Array<String>) {
        val fixture = RunnerFixture(Path.of(args[0]), "ignore-stop") { RunDirectory.create() }
        val server = fixture.start(fixture.config(acceptEula = true).copy(keepRunDir = args[1] == "keep"))
        println("$SERVER_LINE${server.pid} ${server.runDir}")
        System.out.flush()
        Thread.sleep(120_000)
        fixture.close()
    }
}
