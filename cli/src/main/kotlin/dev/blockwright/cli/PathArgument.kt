package dev.blockwright.cli

import java.nio.file.InvalidPathException
import java.nio.file.Path

/** A path typed on the command line. */
internal object PathArgument {
    /** [name] says in the refusal which argument it was; the text itself is not repeated. */
    fun parse(name: String, text: String): Path = try {
        Path.of(text)
    } catch (e: InvalidPathException) {
        // Windows refuses a wildcard a shell did not expand.
        throw UsageException("$name is not a usable path: ${e.reason}")
    }
}
