package dev.blockwright.orchestrator.scenario

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * The directories of a batch's runs, `runs/t<NN>-<name>-r<NNN>` under [reportDir]. A run's directory is the only thing
 * ever removed, and no link in or at it is followed.
 */
internal class RunEvidence(private val reportDir: Path, private val keepPassed: Boolean) {
    /** The empty directory of run [run] of the [test]th test, both from 1; not yet created. */
    fun prepare(test: Int, name: String, run: Int): Path {
        val runs = reportDir.resolve(DIRECTORY)
        if (Files.exists(runs, LinkOption.NOFOLLOW_LINKS) && isLink(attributes(runs))) throw IOException("$DIRECTORY is a link")
        val directory = runs.resolve(runName(test, name, run))
        delete(directory)
        return directory
    }

    /** Writes the reports into [directory], or removes it for a passed run nobody asked to keep. Null when removed. */
    fun keep(directory: Path, result: ScenarioResult): Path? {
        if (result.status == ResultStatus.PASSED && !keepPassed) {
            // A passed run stays passed when something still holds one of its files.
            return try {
                delete(directory)
                null
            } catch (_: IOException) {
                directory
            }
        }
        ScenarioReports.write(result, directory)
        return directory
    }

    private fun delete(directory: Path) {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(
            directory,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!isLink(attrs)) return FileVisitResult.CONTINUE
                    Files.delete(dir)
                    return FileVisitResult.SKIP_SUBTREE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    private fun attributes(path: Path) = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)

    /** A Windows junction is no symbolic link to Java, only an `other` directory, and a walk would enter it. */
    private fun isLink(attributes: BasicFileAttributes) = attributes.isSymbolicLink || attributes.isOther

    companion object {
        private const val DIRECTORY = "runs"
        private const val NAME_CHARS = 60
        private val UNSAFE = Regex("[^A-Za-z0-9._-]")

        /** [name] as part of a file name. */
        fun fileSafe(name: String) = name.replace(UNSAFE, "_").take(NAME_CHARS)

        /** `t<NN>-<name>-r<NNN>`, what run [run] of the [test]th test is called. */
        fun runName(test: Int, name: String, run: Int) =
            "t${test.toString().padStart(2, '0')}-${fileSafe(name)}-r${run.toString().padStart(3, '0')}"
    }
}
