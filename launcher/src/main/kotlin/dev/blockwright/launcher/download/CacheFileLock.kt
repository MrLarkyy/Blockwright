package dev.blockwright.launcher.download

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.util.concurrent.locks.ReentrantLock

/**
 * Exclusive access to one cache entry across threads and processes. A JVM may hold only one `FileLock` per file,
 * so threads first serialise on an in-process lock, then the holder takes the OS lock on the lock file. Lock
 * files stay on disk: deleting one would let two processes lock different inodes of the same name.
 *
 * The OS lock is polled rather than waited for: on Linux it belongs to the process, not the thread, so two processes
 * whose threads hold different entries and wait for each other's look like a cycle, and a blocking `lock()` fails
 * with "Resource deadlock avoided" although each holder releases on its own.
 */
object CacheFileLock {
    private const val RETRY_MILLIS = 50L

    private class Entry {
        val lock = ReentrantLock()
        var users = 0
    }

    private val entries = HashMap<Path, Entry>()

    fun <T> withLock(lockFile: Path, block: () -> T): T {
        val key = lockFile.toAbsolutePath().normalize()
        val entry = synchronized(entries) { entries.getOrPut(key) { Entry() }.also { it.users++ } }
        try {
            entry.lock.lockInterruptibly()
            try {
                Files.createDirectories(key.parent)
                FileChannel.open(key, CREATE, WRITE).use { channel ->
                    acquire(channel).use { return block() }
                }
            } finally {
                entry.lock.unlock()
            }
        } finally {
            synchronized(entries) {
                entry.users--
                if (entry.users == 0) entries.remove(key)
            }
        }
    }

    /** Interrupting the thread ends the wait. */
    private fun acquire(channel: FileChannel): FileLock {
        while (true) {
            channel.tryLock()?.let { return it }
            Thread.sleep(RETRY_MILLIS)
        }
    }
}
