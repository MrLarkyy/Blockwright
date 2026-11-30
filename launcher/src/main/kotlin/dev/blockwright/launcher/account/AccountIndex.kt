package dev.blockwright.launcher.account

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/** The non-secret list of signed-in accounts in the user's config directory, replaced atomically on every change. */
class AccountIndex(private val file: Path) {
    private val json = Json { prettyPrint = true }
    private val serializer = ListSerializer(AccountRecord.serializer())

    @Synchronized
    fun list(): List<AccountRecord> {
        if (Files.notExists(file)) return emptyList()
        return try {
            json.decodeFromString(serializer, Files.readString(file))
        } catch (e: Exception) {
            throw AccountException("the account list ${file.fileName} is unreadable", e)
        }
    }

    @Synchronized
    fun put(record: AccountRecord) {
        write(list().filterNot { it.uuid == record.uuid } + record)
    }

    @Synchronized
    fun remove(uuid: String) {
        write(list().filterNot { it.uuid == uuid })
    }

    private fun write(records: List<AccountRecord>) {
        try {
            val dir = file.toAbsolutePath().parent
            Files.createDirectories(dir)
            val temp = Files.createTempFile(dir, "accounts", ".tmp")
            try {
                restrictToOwner(temp)
                Files.writeString(temp, json.encodeToString(serializer, records))
                move(temp)
            } finally {
                Files.deleteIfExists(temp)
            }
        } catch (e: IOException) {
            throw AccountException("the account list ${file.fileName} could not be written", e)
        }
    }

    private fun move(temp: Path) {
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun restrictToOwner(path: Path) {
        if (path.fileSystem.supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
        }
    }

    companion object {
        const val FILE_NAME = "accounts.json"

        /** `%APPDATA%\blockwright`, `~/Library/Application Support/blockwright` or `$XDG_CONFIG_HOME/blockwright`. */
        fun userFile(
            osName: String = System.getProperty("os.name"),
            env: (String) -> String? = System::getenv,
            home: Path = Path.of(System.getProperty("user.home")),
        ): Path {
            val os = osName.lowercase()
            val base = when {
                os.startsWith("windows") -> env("APPDATA")?.let(Path::of) ?: home.resolve("AppData/Roaming")
                os.startsWith("mac") -> home.resolve("Library/Application Support")
                else -> env("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of) ?: home.resolve(".config")
            }
            return base.resolve("blockwright").resolve(FILE_NAME)
        }
    }
}
