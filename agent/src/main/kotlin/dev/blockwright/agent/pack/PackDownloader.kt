package dev.blockwright.agent.pack

/** Reads a pack into a digest and nothing else: the bytes are never stored, unpacked or applied. */
fun interface PackDownloader {
    /** Blocks until done; [sha1] (40 hex) is checked when not null; never throws. */
    fun download(url: String, sha1: String?, limits: PackLimits, cancel: PackCancel): PackDownloadResult
}
