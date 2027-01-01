package dev.blockwright.launcher

import java.io.UncheckedIOException
import java.nio.file.FileSystemException

/** What a failure says in run results and reports, which leave the machine. */
object FailureText {
    /** The message, except that a file system failure names its file without the directories above it. */
    fun of(error: Throwable): String? = when (error) {
        is UncheckedIOException -> of(error.cause!!)
        // The JDK's own message is the absolute path, often the only thing it says.
        is FileSystemException -> {
            val name = error.file?.substringAfterLast('/')?.substringAfterLast('\\')
            val reason = error.reason?.let { " ($it)" }.orEmpty()
            "${error::class.simpleName}: ${name.orEmpty()}$reason"
        }
        else -> error.message
    }
}
