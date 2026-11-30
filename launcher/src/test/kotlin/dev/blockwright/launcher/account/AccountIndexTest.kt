package dev.blockwright.launcher.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries

class AccountIndexTest {
    @TempDir lateinit var dir: Path

    private val a = AccountRecord("00000000-0000-0000-0000-000000000001", "Alex", "c1")
    private val b = AccountRecord("00000000-0000-0000-0000-000000000002", "Steve", "c1")

    @Test
    fun aMissingFileIsAnEmptyList() {
        assertTrue(AccountIndex(dir.resolve("none/accounts.json")).list().isEmpty())
    }

    @Test
    fun recordsAreReplacedByUuidAndRemoved() {
        val index = AccountIndex(dir.resolve("cfg/accounts.json"))
        index.put(a)
        index.put(b)
        index.put(a.copy(name = "Alexa"))
        assertEquals(listOf(b, a.copy(name = "Alexa")), index.list())

        index.remove(b.uuid)
        assertEquals(listOf(a.copy(name = "Alexa")), AccountIndex(dir.resolve("cfg/accounts.json")).list())
    }

    @Test
    fun noTemporaryFileIsLeftBehind() {
        AccountIndex(dir.resolve("accounts.json")).put(a)
        assertEquals(listOf("accounts.json"), dir.listDirectoryEntries().map { it.fileName.toString() })
    }

    @Test
    fun aCorruptFileIsAnAccountErrorNotACrash() {
        Files.writeString(dir.resolve("accounts.json"), "{not json")
        assertThrows<AccountException> { AccountIndex(dir.resolve("accounts.json")).list() }
    }

    @Test
    fun theFileLivesInThePerOsConfigDirectory() {
        val home = Path.of("/home/u")
        assertEquals(Path.of("C:/Users/u/AppData/Roaming/blockwright/accounts.json"), AccountIndex.userFile("Windows 11", { if (it == "APPDATA") "C:/Users/u/AppData/Roaming" else null }, home))
        assertEquals(home.resolve("Library/Application Support/blockwright/accounts.json"), AccountIndex.userFile("Mac OS X", { null }, home))
        assertEquals(home.resolve(".config/blockwright/accounts.json"), AccountIndex.userFile("Linux", { null }, home))
        assertEquals(Path.of("/x/blockwright/accounts.json"), AccountIndex.userFile("Linux", { if (it == "XDG_CONFIG_HOME") "/x" else null }, home))
    }
}
