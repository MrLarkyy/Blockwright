package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Windows Credential Manager through `advapi32` (CredWriteW, CredReadW, CredDeleteW, CredFree) with the JDK's foreign
 * function API; no helper process, no native library of ours. The secret lives in the credential's blob, which
 * Windows protects for the signed-in user.
 */
class WindowsCredentialStore : SecretStore {
    private val callState = Linker.Option.captureCallState("GetLastError")
    private val lastError = Linker.Option.captureStateLayout().varHandle(MemoryLayout.PathElement.groupElement("GetLastError"))
    private val credWrite = handle("CredWriteW", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT), true)
    private val credRead = handle(
        "CredReadW",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
        true,
    )
    private val credDelete = handle(
        "CredDeleteW",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT),
        true,
    )
    private val credFree = handle("CredFree", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS), false)

    override fun put(key: String, secret: Secret) {
        val blob = secret.reveal().toByteArray(Charsets.UTF_8)
        try {
            if (blob.size > MAX_BLOB_BYTES) throw AccountException("the sign-in is too large for the Windows Credential Manager")
            Arena.ofConfined().use { arena ->
                val credential = arena.allocate(CREDENTIAL_SIZE, ALIGNMENT)
                val blobMemory = arena.allocate(blob.size.toLong().coerceAtLeast(1))
                MemorySegment.copy(MemorySegment.ofArray(blob), 0, blobMemory, 0, blob.size.toLong())
                credential.set(ValueLayout.JAVA_INT, TYPE_OFFSET, TYPE_GENERIC)
                credential.set(ValueLayout.ADDRESS, TARGET_OFFSET, wide(arena, key))
                credential.set(ValueLayout.JAVA_INT, BLOB_SIZE_OFFSET, blob.size)
                credential.set(ValueLayout.ADDRESS, BLOB_OFFSET, blobMemory)
                credential.set(ValueLayout.JAVA_INT, PERSIST_OFFSET, PERSIST_LOCAL_MACHINE)
                credential.set(ValueLayout.ADDRESS, USER_NAME_OFFSET, wide(arena, SecretStore.SERVICE))
                val state = arena.allocate(Linker.Option.captureStateLayout())
                val ok = credWrite.invoke(state, credential, 0) as Int
                blobMemory.fill(0)
                if (ok == 0) throw AccountException("the Windows Credential Manager refused to store the sign-in (error ${error(state)})")
            }
        } finally {
            blob.fill(0)
        }
    }

    override fun get(key: String): Secret? = Arena.ofConfined().use { arena ->
        val state = arena.allocate(Linker.Option.captureStateLayout())
        val out = arena.allocate(ValueLayout.ADDRESS)
        val ok = credRead.invoke(state, wide(arena, key), TYPE_GENERIC, 0, out) as Int
        if (ok == 0) {
            val code = error(state)
            if (code == ERROR_NOT_FOUND) return null
            throw AccountException("the Windows Credential Manager could not be read (error $code)")
        }
        val credential = out.get(ValueLayout.ADDRESS, 0).reinterpret(CREDENTIAL_SIZE)
        try {
            val size = credential.get(ValueLayout.JAVA_INT, BLOB_SIZE_OFFSET)
            val bytes = credential.get(ValueLayout.ADDRESS, BLOB_OFFSET).reinterpret(size.toLong()).toArray(ValueLayout.JAVA_BYTE)
            Secret(String(bytes, Charsets.UTF_8)).also { bytes.fill(0) }
        } finally {
            credFree.invoke(credential)
        }
    }

    override fun delete(key: String) {
        Arena.ofConfined().use { arena ->
            val state = arena.allocate(Linker.Option.captureStateLayout())
            val ok = credDelete.invoke(state, wide(arena, key), TYPE_GENERIC, 0) as Int
            val code = if (ok == 0) error(state) else 0
            if (ok == 0 && code != ERROR_NOT_FOUND) throw AccountException("the Windows Credential Manager could not remove the sign-in (error $code)")
        }
    }

    private fun error(state: MemorySegment): Int = lastError.get(state, 0L) as Int

    private fun wide(arena: Arena, text: String): MemorySegment = arena.allocateFrom(text, Charsets.UTF_16LE)

    private fun handle(name: String, descriptor: FunctionDescriptor, capturesError: Boolean): MethodHandle {
        val symbol = ADVAPI.find(name).orElseThrow { AccountException("the Windows Credential Manager is not available") }
        val linker = Linker.nativeLinker()
        return if (capturesError) linker.downcallHandle(symbol, descriptor, callState) else linker.downcallHandle(symbol, descriptor)
    }

    private companion object {
        val ADVAPI: SymbolLookup = SymbolLookup.libraryLookup("advapi32", Arena.global())

        // CREDENTIALW on 64-bit Windows: Flags 0, Type 4, TargetName 8, Comment 16, LastWritten 24, CredentialBlobSize 32,
        // CredentialBlob 40, Persist 48, AttributeCount 52, Attributes 56, TargetAlias 64, UserName 72.
        const val CREDENTIAL_SIZE = 80L
        const val ALIGNMENT = 8L
        const val TYPE_OFFSET = 4L
        const val TARGET_OFFSET = 8L
        const val BLOB_SIZE_OFFSET = 32L
        const val BLOB_OFFSET = 40L
        const val PERSIST_OFFSET = 48L
        const val USER_NAME_OFFSET = 72L
        const val TYPE_GENERIC = 1
        const val PERSIST_LOCAL_MACHINE = 2
        const val MAX_BLOB_BYTES = 2560
        const val ERROR_NOT_FOUND = 1168
    }
}
