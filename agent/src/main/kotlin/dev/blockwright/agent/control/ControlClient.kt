package dev.blockwright.agent.control

import dev.blockwright.protocol.CloseCodes
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.ScreenChanged
import dev.blockwright.protocol.message.Stopping
import net.minecraft.client.Minecraft
import java.net.URI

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
) {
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

    fun stopping(reason: String) = session.sendEvent(Stopping(ControlText.cap(reason)))

    private companion object {
        const val HOOK_WAIT_MILLIS = 1000L
        val NO_SCREEN_YET: String? = "\u0000"
    }
}
