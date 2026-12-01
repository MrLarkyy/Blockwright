package dev.blockwright.agent.pack

import dev.blockwright.protocol.ResourcePackPolicy
import dev.blockwright.protocol.message.PackStatus
import java.util.UUID
import java.util.concurrent.Executor

/**
 * Answers every resource pack a server pushes according to the session's policy, with the statuses vanilla sends for
 * a player's choice. Under `accept` the pack is read into a digest on a background thread; nothing is stored or
 * applied. All entry points and the results run on the client thread ([onClientThread]); a result that arrives
 * after its pack was popped or replaced, or after the connection changed, is dropped. [connection] tokens are only
 * compared by identity.
 */
class ResourcePackHandler(
    private val policy: ResourcePackPolicy,
    private val downloader: PackDownloader,
    private val sink: PackStatusSink,
    private val events: PackEventSink,
    private val limits: PackLimits,
    private val background: Lazy<Executor>,
    private val onClientThread: Executor,
) {
    private class Pending(val offer: PackOffer, val cancel: PackCancel = PackCancel())

    private var connection: Any? = null
    private val pending = LinkedHashMap<UUID, Pending>()

    fun offer(connection: Any, offer: PackOffer) {
        adopt(connection)
        pending.remove(offer.id)?.cancel?.cancel()
        events.offered(offer)
        if (!PackUrls.isFetchable(offer.url)) return send(connection, offer.id, PackStatus.INVALID_URL)
        when (policy) {
            ResourcePackPolicy.DECLINE -> send(connection, offer.id, PackStatus.DECLINED)
            ResourcePackPolicy.FAIL_DOWNLOAD -> {
                send(connection, offer.id, PackStatus.ACCEPTED)
                send(connection, offer.id, PackStatus.FAILED_DOWNLOAD, PackFailure.POLICY)
            }
            ResourcePackPolicy.TIMEOUT -> send(connection, offer.id, PackStatus.ACCEPTED)
            ResourcePackPolicy.ACCEPT -> download(connection, offer)
        }
    }

    /** The server removed one pack, or all of them; vanilla sends no status for it. */
    fun pop(connection: Any, id: UUID?) {
        adopt(connection)
        if (id == null) {
            pending.values.forEach { it.cancel.cancel() }
            pending.clear()
        } else {
            pending.remove(id)?.cancel?.cancel()
        }
        events.removed(id)
    }

    /** The connection ended: stops every download and forgets the packs. */
    fun reset() {
        pending.values.forEach { it.cancel.cancel() }
        pending.clear()
        connection = null
    }

    private fun adopt(connection: Any) {
        if (this.connection === connection) return
        reset()
        this.connection = connection
    }

    private fun download(connection: Any, offer: PackOffer) {
        send(connection, offer.id, PackStatus.ACCEPTED)
        if (pending.size >= MAX_PENDING) return send(connection, offer.id, PackStatus.FAILED_DOWNLOAD, PackFailure.TOO_MANY_PACKS)
        val entry = Pending(offer)
        pending[offer.id] = entry
        val sha1 = offer.hash.takeIf { SHA1.matches(it) }
        background.value.execute {
            val result = if (entry.cancel.cancelled) PackDownloadResult.Failed(PackFailure.CANCELLED) else runDownload(offer, sha1, entry.cancel)
            onClientThread.execute { complete(connection, entry, result) }
        }
    }

    private fun runDownload(offer: PackOffer, sha1: String?, cancel: PackCancel): PackDownloadResult = try {
        downloader.download(offer.url, sha1, limits, cancel)
    } catch (_: Exception) {
        PackDownloadResult.Failed(PackFailure.IO_ERROR)
    }

    private fun complete(connection: Any, entry: Pending, result: PackDownloadResult) {
        if (this.connection !== connection || pending[entry.offer.id] !== entry) return
        pending.remove(entry.offer.id)
        val id = entry.offer.id
        when (result) {
            is PackDownloadResult.Verified -> {
                send(connection, id, PackStatus.DOWNLOADED)
                send(connection, id, PackStatus.SUCCESSFULLY_LOADED)
            }
            is PackDownloadResult.Failed -> send(connection, id, PackStatus.FAILED_DOWNLOAD, result.reason)
        }
    }

    private fun send(connection: Any, id: UUID, status: PackStatus, reason: String? = null) {
        sink.send(connection, id, status)
        events.status(id, status, reason)
    }

    private companion object {
        const val MAX_PENDING = 16
        val SHA1 = Regex("^[a-fA-F0-9]{40}$")
    }
}
