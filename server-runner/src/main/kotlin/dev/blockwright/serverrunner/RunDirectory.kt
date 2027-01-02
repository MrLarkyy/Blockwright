package dev.blockwright.serverrunner

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.UserPrincipal
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.listDirectoryEntries
import kotlin.math.abs

/**
 * Throwaway server directories; removal retries because Windows releases file handles of a killed JVM late.
 * Each directory records its owner (the launching JVM) and, once started, the server process in [OWNERS_FILE], so a
 * later start can remove the directory, and the orphaned server, of an owner that was killed without hooks ([sweep]).
 */
object RunDirectory {
    const val PAPER_PREFIX = "blockwright-paper-"
    const val VELOCITY_PREFIX = "blockwright-velocity-"
    const val OWNERS_FILE = "blockwright-owners"
    private const val PROBE_PREFIX = "blockwright-probe-"
    private const val OWNER = "owner"
    private const val SERVER = "server"
    private const val KEPT = "kept"
    // Linux derives a start time from the boot time, which a clock step moves by whole seconds.
    private const val START_TOLERANCE_MILLIS = 5000L

    // With the pause of [delete] about 10 s: a dying server gives up its files late.
    private const val DELETE_ATTEMPTS = 50

    fun create(prefix: String = PAPER_PREFIX): Path =
        Files.createTempDirectory(prefix).also { record(it, OWNER, ProcessHandle.current()) }

    fun recordServer(dir: Path, server: ProcessHandle) = record(dir, SERVER, server)

    /** Marks a directory the user asked to keep, so [sweep] never removes it. */
    fun markKept(dir: Path) = record(dir, KEPT, ProcessHandle.current())

    @OptIn(ExperimentalPathApi::class)
    fun delete(dir: Path, attempts: Int = DELETE_ATTEMPTS, pauseMillis: Long = 200, pause: (Long) -> Unit = Thread::sleep): Boolean {
        val owners = dir.resolve(OWNERS_FILE)
        val records = runCatching { Files.readAllBytes(owners) }.getOrNull()
        try {
            repeat(attempts) { attempt ->
                try {
                    dir.deleteRecursively()
                    return true
                } catch (_: IOException) {
                    if (attempt < attempts - 1) pause(pauseMillis)
                }
            }
            return !Files.exists(dir)
        } finally {
            // A partial delete can take the record with it, and no later sweep would take a directory without one.
            if (records != null && Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) && Files.notExists(owners)) {
                runCatching { Files.write(owners, records) }
            }
        }
    }

    /** [delete] for a caller that was interrupted: the pauses between attempts run, the interrupt flag survives. */
    internal fun deleteDespiteInterrupt(dir: Path): Boolean {
        val interrupted = Thread.interrupted()
        try {
            return delete(dir)
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    /**
     * Removes the run directories in [root] whose recorded owner is gone, killing a server it left running; returns the
     * removed ones. Left alone: a symbolic link, another user's directory, one without a readable record, a kept one,
     * and one whose server cannot be told apart from a stranger that reuses its pid. Locked directories, whoever ended
     * their servers, share about 10 s of retries per sweep, so ones that never delete do not add up; after that each
     * gets one attempt and is left to the next start.
     */
    fun sweep(
        root: Path = Path.of(System.getProperty("java.io.tmpdir")),
        pause: (Long) -> Unit = Thread::sleep,
        ownerOf: (Path) -> UserPrincipal = { Files.getOwner(it, LinkOption.NOFOLLOW_LINKS) },
    ): List<Path> {
        val candidates = listOf(PAPER_PREFIX, VELOCITY_PREFIX).flatMap { prefix ->
            runCatching { root.listDirectoryEntries("$prefix*") }.getOrDefault(emptyList())
        }
        if (candidates.isEmpty()) return emptyList()
        val user = currentUser(root, ownerOf) ?: return emptyList()
        var retries = DELETE_ATTEMPTS - 1
        val budgeted: (Long) -> Unit = { millis ->
            retries--
            pause(millis)
        }
        return candidates.filter { dir ->
            !Thread.currentThread().isInterrupted && remove(dir, user, 1 + retries, budgeted, ownerOf)
        }
    }

    private fun remove(
        dir: Path,
        user: UserPrincipal,
        attempts: Int,
        pause: (Long) -> Unit,
        ownerOf: (Path) -> UserPrincipal,
    ): Boolean = try {
        Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) && ownerOf(dir) == user && isAbandoned(dir) &&
            delete(dir, attempts = attempts, pause = pause)
    } catch (_: InterruptedException) {
        // Restored for the start that runs this sweep.
        Thread.currentThread().interrupt()
        false
    } catch (_: Exception) {
        false
    }

    /** The owner of a directory this process creates, which is not always the user's own account (Windows, elevated). */
    private fun currentUser(root: Path, ownerOf: (Path) -> UserPrincipal): UserPrincipal? = runCatching {
        val probe = Files.createTempDirectory(root, PROBE_PREFIX)
        try {
            ownerOf(probe)
        } finally {
            Files.delete(probe)
        }
    }.getOrNull()

    /** True once nothing recorded for [dir] runs any more; an orphaned server is killed to get there. */
    private fun isAbandoned(dir: Path): Boolean {
        val file = dir.resolve(OWNERS_FILE)
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return false
        val records = Files.readAllLines(file).map { parse(it) ?: return false }.toMap()
        if (KEPT in records) return false
        val owner = records[OWNER] ?: return false
        if (liveHandle(owner) != null) return false
        val server = records[SERVER] ?: return true
        val handle = liveHandle(server) ?: return true
        // Killing needs proof that this is the recorded process.
        if (server.startMillis == null || !handle.info().startInstant().isPresent) return false
        ProcessTree.kill(handle)
        return !handle.isAlive
    }

    private fun record(dir: Path, role: String, process: ProcessHandle) {
        val start = process.info().startInstant().map { it.toEpochMilli().toString() }.orElse("-")
        Files.writeString(
            dir.resolve(OWNERS_FILE),
            "$role ${process.pid()} $start\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    private fun parse(line: String): Pair<String, Recorded>? {
        val parts = line.trim().split(' ')
        if (parts.size != 3) return null
        val pid = parts[1].toLongOrNull() ?: return null
        return parts[0] to Recorded(pid, parts[2].toLongOrNull())
    }

    /**
     * The process still running as [recorded], or null. A reused pid with another start time is a different process;
     * the tolerance keeps a live one whose start time reads a little differently later.
     */
    private fun liveHandle(recorded: Recorded): ProcessHandle? {
        val handle = ProcessHandle.of(recorded.pid).orElse(null)?.takeIf { it.isAlive } ?: return null
        val start = recorded.startMillis ?: return handle
        val same = handle.info().startInstant().map { abs(it.toEpochMilli() - start) < START_TOLERANCE_MILLIS }.orElse(true)
        return handle.takeIf { same }
    }

    private class Recorded(val pid: Long, val startMillis: Long?)
}
