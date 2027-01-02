package dev.blockwright.serverrunner

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.attribute.UserPrincipal
import java.util.concurrent.TimeUnit

class RunDirectoryTest {
    @TempDir lateinit var root: Path

    private val processes = mutableListOf<Process>()
    private val unlocks = mutableListOf<() -> Unit>()
    private val self = ProcessHandle.current()
    private val selfStart = startOf(self)

    @AfterEach
    fun endProcesses() {
        unlocks.forEach { it() }
        processes.forEach { it.destroyForcibly().waitFor() }
    }

    private fun startOf(process: ProcessHandle): String =
        process.info().startInstant().map { it.toEpochMilli().toString() }.orElse("-")

    private fun runDir(name: String, owners: String?, prefix: String = RunDirectory.PAPER_PREFIX): Path {
        val dir = Files.createDirectories(root.resolve(prefix + name))
        Files.writeString(dir.resolve("server.properties"), "online-mode=false\n")
        owners?.let { Files.writeString(dir.resolve(RunDirectory.OWNERS_FILE), it) }
        return dir
    }

    private fun sleeper(): Process = ProcessBuilder(FakeServers.command("sleep"))
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .start()
        .also { processes += it }

    private fun deadPid(): Long = sleeper().let { it.destroyForcibly().waitFor(); it.pid() }

    /** Makes one subdirectory of [dir] undeletable, as a server that still holds a file does. */
    private fun lock(dir: Path) {
        val busy = Files.createDirectory(dir.resolve("busy"))
        if (System.getProperty("os.name").startsWith("Windows")) {
            val holder = ProcessBuilder("cmd", "/c", "pause").directory(busy.toFile()).start()
            processes += holder
            // cmd takes hold of its directory while it starts; its prompt shows that it has.
            holder.inputStream.read()
            unlocks += { holder.destroyForcibly().waitFor() }
        } else {
            Files.writeString(busy.resolve("held"), "x")
            Files.setPosixFilePermissions(busy, PosixFilePermissions.fromString("r-x------"))
            unlocks += { Files.setPosixFilePermissions(busy, PosixFilePermissions.fromString("rwx------")) }
            // Root writes anywhere, so nothing can be locked for it.
            assumeFalse(Files.isWritable(busy))
        }
    }

    @Test
    fun killsTheOrphanedServerOfADeadOwnerAndRemovesItsDirectory() {
        val server = sleeper()
        assumeTrue(startOf(server.toHandle()) != "-")
        val dir = runDir("orphan", "owner ${deadPid()} -\n")
        RunDirectory.recordServer(dir, server.toHandle())

        assertEquals(listOf(dir), RunDirectory.sweep(root))
        assertTrue(server.waitFor(10, TimeUnit.SECONDS))
        assertFalse(Files.exists(dir))
    }

    @Test
    fun aLiveOwnerKeepsItsServerAndDirectory() {
        val server = sleeper()
        val dir = runDir("parallel", "owner ${self.pid()} $selfStart\n")
        RunDirectory.recordServer(dir, server.toHandle())

        assertEquals(emptyList<Path>(), RunDirectory.sweep(root))
        assertTrue(server.isAlive)
        assertTrue(Files.exists(dir))
    }

    @Test
    fun aLiveOwnerWhoseStartTimeShiftedWithTheClockKeepsItsDirectory() {
        assumeTrue(selfStart != "-")
        val dir = runDir("stepped", "owner ${self.pid()} ${selfStart.toLong() + 2000}\n")

        assertEquals(emptyList<Path>(), RunDirectory.sweep(root))
        assertTrue(Files.exists(dir))
    }

    @Test
    fun aDirectoryReleasedTwoSecondsIntoTheSweepIsStillRemoved() {
        val dir = runDir("slow", "owner ${deadPid()} -\n")
        lock(dir)
        var waited = 0L

        val removed = RunDirectory.sweep(root, pause = { millis ->
            waited += millis
            if (waited == 2000L) unlocks.removeLast().invoke()
        })

        assertEquals(listOf(dir), removed)
    }

    @Test
    fun aDirectoryReleasedTwoSecondsIntoADeleteIsStillRemoved() {
        val dir = runDir("stopping", null)
        lock(dir)
        var waited = 0L

        val removed = RunDirectory.delete(dir, pause = { millis ->
            waited += millis
            if (waited == 2000L) unlocks.removeLast().invoke()
        })

        assertTrue(removed)
    }

    @Test
    fun directoriesThatNeverDeleteShareOneTenSecondBudget() {
        val dead = deadPid()
        lock(runDir("stuck-1", "owner $dead -\n"))
        lock(runDir("stuck-2", "owner $dead -\n"))
        var waited = 0L

        RunDirectory.sweep(root, pause = { waited += it })

        assertTrue(waited <= 10_000L, "the sweep waited $waited ms")
    }

    @Test
    fun aReusedServerPidIsNotKilledButTheDirectoryIsRemoved() {
        val stranger = sleeper()
        assumeTrue(startOf(stranger.toHandle()) != "-")
        val dir = runDir("reused", "owner ${deadPid()} -\nserver ${stranger.pid()} 0\n")

        assertEquals(listOf(dir), RunDirectory.sweep(root))
        assertTrue(stranger.isAlive)
    }

    @Test
    fun aServerWithAnUnknownStartTimeIsNeitherKilledNorRemoved() {
        val server = sleeper()
        val dir = runDir("unknown", "owner ${deadPid()} -\nserver ${server.pid()} -\n")

        assertEquals(emptyList<Path>(), RunDirectory.sweep(root))
        assertTrue(server.isAlive)
        assertTrue(Files.exists(dir))
    }

    @Test
    fun leavesKeptUnrecordedAndGarbledDirectoriesAlone() {
        val dead = deadPid()
        val kept = runDir("kept", "owner $dead -\n")
        RunDirectory.markKept(kept)
        val unrecorded = runDir("unrecorded", null)
        val noOwner = runDir("no-owner", "server $dead -\n")
        val garbled = runDir("garbled", "owner $dead -\nserver 12")

        assertEquals(emptyList<Path>(), RunDirectory.sweep(root))
        assertEquals(listOf(true, true, true, true), listOf(kept, unrecorded, noOwner, garbled).map(Files::exists))
    }

    @Test
    fun aSymbolicLinkIsNotFollowed() {
        val target = Files.createDirectory(root.resolve("elsewhere"))
        Files.writeString(target.resolve(RunDirectory.OWNERS_FILE), "owner ${deadPid()} -\n")
        val link = root.resolve(RunDirectory.PAPER_PREFIX + "link")
        assumeTrue(runCatching { Files.createSymbolicLink(link, target) }.isSuccess, "links are not permitted here")

        assertEquals(emptyList<Path>(), RunDirectory.sweep(root))
        assertTrue(Files.exists(target.resolve(RunDirectory.OWNERS_FILE)))
        assertTrue(Files.isSymbolicLink(link))
    }

    @Test
    fun anotherUsersDirectoryIsLeftAlone() {
        val dead = deadPid()
        val mine = runDir("mine", "owner $dead -\n")
        val foreign = runDir("foreign", "owner $dead -\n")
        val stranger = UserPrincipal { "someone-else" }

        val removed = RunDirectory.sweep(root) { if (it == foreign) stranger else Files.getOwner(it) }

        assertEquals(listOf(mine), removed)
        assertTrue(Files.exists(foreign))
    }

    @Test
    fun sweepsBothPrefixesAndNoOtherName() {
        val dead = deadPid()
        val paper = runDir("a", "owner $dead -\n")
        val velocity = runDir("b", "owner $dead -\n", RunDirectory.VELOCITY_PREFIX)
        val other = runDir("c", "owner $dead -\n", "blockwright-client-")

        assertEquals(setOf(paper, velocity), RunDirectory.sweep(root).toSet())
        assertTrue(Files.exists(other))
    }

    @Test
    fun aDirectoryOnlyPartlyDeletedIsRemovedByALaterSweep() {
        val dir = runDir("locked", "owner ${deadPid()} -\n")
        lock(dir)

        assertFalse(RunDirectory.delete(dir, attempts = 1))
        unlocks.removeLast().invoke()

        assertEquals(listOf(dir), RunDirectory.sweep(root))
    }
}
