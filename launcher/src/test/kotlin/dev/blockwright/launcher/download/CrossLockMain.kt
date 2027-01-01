package dev.blockwright.launcher.download

import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * Run in a child JVM: one thread holds the second lock until stdin closes while the main thread waits for the first.
 * Prints `holding` once the second is held, then `done` or why waiting for the first failed.
 */
object CrossLockMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val (wanted, held) = args.map(Path::of)
        val holding = CountDownLatch(1)
        val holder = thread {
            CacheFileLock.withLock(held) {
                holding.countDown()
                System.`in`.readAllBytes()
            }
        }
        holding.await()
        println("holding")
        println(runCatching { CacheFileLock.withLock(wanted) {} }.fold({ "done" }, { it.toString() }))
        holder.join()
    }
}
