package dev.blockwright.agent.control

import dev.blockwright.agent.pack.PackReports
import dev.blockwright.protocol.CloseCodes
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.PackStatus
import dev.blockwright.protocol.message.ResourcePackOffered
import dev.blockwright.protocol.message.ResourcePackRemoved
import dev.blockwright.protocol.message.ResourcePackStatus
import dev.blockwright.protocol.message.ScreenChanged
import dev.blockwright.protocol.message.Stopping
import net.minecraft.client.Minecraft
import java.net.URI
import java.util.UUID

/**
 * The agent's control connection to the orchestrator: connects in the background, answers requests on the client
 * thread ([onClientTick]) and reports events. Everything here is best effort once the channel is lost; the session
 * then asks for the client to stop.
 */
class ControlClient(
    uri: URI,
    token: String,
    hello: Hello,
    private val game: Lazy<GameControl>,
    shutdown: (String) -> Unit,
    report: (String) -> Unit,
) : PackReports {
    private val transport = JdkControlTransport(uri, token)
    private val session: ControlSession
    private val dispatcher = ControlDispatcher(game, { session.send(it) })
    private val gate = SystemMessageGate({ session.sendEvent(it) })
    private var screen: String? = NO_SCREEN_YET

    init {
        session = ControlSession(transport, hello, dispatcher, shutdown, report)
    }

    fun start() {
        transport.connect(session)
        Runtime.getRuntime().addShutdownHook(Thread({ transport.closeAndFlush(CloseCodes.NORMAL, "client stopping", HOOK_WAIT_MILLIS) }, "blockwright-control-close"))
    }

    /** End of a client tick: runs the waiting requests, then reports a changed screen. */
    fun onClientTick(minecraft: Minecraft) {
        gate.tick()
        dispatcher.drain()
        val current = minecraft.gui.screen()?.javaClass?.simpleName
        if (current != screen) {
            screen = current
            session.sendEvent(ScreenChanged(current?.let(ControlText::cap)))
        }
    }

    /** A system message arrived: it joins the open command window and, within the per-tick cap, goes out as an event. */
    fun systemMessage(line: SystemLine) {
        game.value.systemMessage(line)
        gate.offer(line)
    }

    fun joined(player: String) = session.sendEvent(Joined(ControlText.cap(player)))

    fun disconnected(reason: String, key: String? = null) =
        session.sendEvent(Disconnected(ControlText.cap(reason), key?.let(ControlText::cap)))

    fun levelLoading(event: LevelLoading) = session.sendEvent(event)

    fun stopping(reason: String) = session.sendEvent(Stopping(ControlText.cap(reason)))

    /** [url] must already be free of credentials; every text here is the server's and is cut. */
    override fun packOffered(id: UUID, url: String, hash: String, required: Boolean, prompt: String?) = session.sendEvent(
        ResourcePackOffered(id.toString(), ControlText.cap(url), ControlText.cap(hash, MAX_HASH_CHARS), required, prompt?.let(ControlText::cap)),
    )

    override fun packStatus(id: UUID, status: PackStatus, reason: String?) =
        session.sendEvent(ResourcePackStatus(id.toString(), status, reason?.let { ControlText.cap(it, MAX_REASON_CHARS) }))

    override fun packRemoved(id: UUID?) = session.sendEvent(ResourcePackRemoved(id?.toString()))

    private companion object {
        const val HOOK_WAIT_MILLIS = 1000L
        const val MAX_HASH_CHARS = 64
        const val MAX_REASON_CHARS = 64
        val NO_SCREEN_YET: String? = "\u0000"
    }
}
