package dev.blockwright.agent

import dev.blockwright.agent.capture.FrameCounter
import dev.blockwright.agent.capture.MinecraftCaptureHost
import dev.blockwright.agent.capture.ScreenshotCapture
import dev.blockwright.agent.control.ControlClient
import dev.blockwright.agent.control.ControlSetup
import dev.blockwright.agent.control.MinecraftGameControl
import dev.blockwright.agent.control.MoveToController
import dev.blockwright.agent.lifecycle.ParentWatchdog
import dev.blockwright.agent.lifecycle.ShutdownCoordinator
import dev.blockwright.agent.lifecycle.StartupFailures
import dev.blockwright.agent.lifecycle.StdinEofWatcher
import dev.blockwright.agent.pack.ControlPackEvents
import dev.blockwright.agent.pack.HttpPackDownloader
import dev.blockwright.agent.pack.MinecraftPackHeaders
import dev.blockwright.agent.pack.MinecraftPackSink
import dev.blockwright.agent.pack.PackLimits
import dev.blockwright.agent.pack.ResourcePackHandler
import dev.blockwright.agent.trace.InputScript
import dev.blockwright.agent.trace.MovementTracer
import dev.blockwright.protocol.ResourcePackPolicy
import dev.blockwright.protocol.StatusLines
import net.minecraft.client.Minecraft
import java.io.InputStream
import java.io.PrintStream
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors

/** The agent's process-wide state; the mixins reach it through the Kotlin hooks that delegate here. */
object Agent {
    @Volatile var profile: AgentProfile = AgentProfile.NONE
        private set

    @Volatile private var statusWriter: AgentStatus? = null

    val status: AgentStatus get() = statusWriter ?: AgentStatus(System.out).also { statusWriter = it }

    val shutdown = ShutdownCoordinator(
        stopClient = ::stopClient,
        onRequest = { reason ->
            status.emit(StatusLines.STOPPING, mapOf("reason" to reason, "skinLookupsBlocked" to SkinLookups.blockedCount))
            control?.stopping(reason)
        },
    )

    val startupFailures = StartupFailures { status.takeIf { profile != AgentProfile.NONE } }

    /** Set when the launcher asked for a movement trace (`blockwright.trace.out`). */
    @Volatile var tracer: MovementTracer? = null
        private set

    /** The walk a `move_to` request runs; it only holds keys, see [MoveToController]. */
    val mover = MoveToController()

    /** Frames the client really rendered since it started; a skipped frame does not count. */
    val frames = FrameCounter()

    /** Set in the snapshot profile only: the on-demand screenshot, and the thing that lets the client render while it runs. */
    @Volatile var capture: ScreenshotCapture? = null
        private set

    /** Set when the launcher gave the client a control endpoint (`blockwright.control.url`). */
    @Volatile var control: ControlClient? = null
        private set

    /** Set when the launcher chose how to answer resource packs (`blockwright.resourcePackPolicy`); null leaves vanilla's prompt. */
    @Volatile var resourcePackPolicy: ResourcePackPolicy? = null
        private set

    // Lazy: the handler and its download thread cost nothing until a server pushes a pack.
    private val packHandler = lazy {
        resourcePackPolicy?.let { policy ->
            ResourcePackHandler(
                policy = policy,
                downloader = HttpPackDownloader(MinecraftPackHeaders::current),
                sink = MinecraftPackSink(),
                events = ControlPackEvents { control },
                limits = PackLimits(),
                background = lazy { Executors.newSingleThreadExecutor { Thread(it, "blockwright-pack-download").apply { isDaemon = true } } },
                onClientThread = { task -> Minecraft.getInstance().execute(task) },
            )
        }
    }

    fun resourcePacks(): ResourcePackHandler? = packHandler.value

    /** The connection ended: running pack downloads stop and their results are dropped. */
    fun resetResourcePacks() {
        if (packHandler.isInitialized()) packHandler.value?.reset()
    }

    /** Called once from the pre-launch entrypoint, before Minecraft's main method runs. */
    fun start(
        profile: AgentProfile,
        out: PrintStream,
        stdin: InputStream,
        parentPid: Long?,
        statusToken: String?,
        trace: Path? = null,
        script: InputScript? = null,
        controlUrl: String? = null,
        controlToken: String? = null,
        resourcePackPolicy: String? = null,
    ) {
        this.profile = profile
        statusWriter = AgentStatus(out, statusToken)
        if (profile == AgentProfile.NONE) return
        this.resourcePackPolicy = resourcePackPolicy?.takeIf { it.isNotBlank() }?.let(ResourcePackPolicy::parse)
        tracer = trace?.let { MovementTracer(it, script ?: InputScript.WALK_JUMP_STRAFE, status) }
        status.emit(StatusLines.STARTING, mapOf("profile" to profile.property))
        StdinEofWatcher(stdin) { shutdown.request("stdin-closed") }.start()
        parentPid?.let { ParentWatchdog(it) { shutdown.request("parent-exited") }.start() }
        if (profile == AgentProfile.SNAPSHOT) {
            capture = ScreenshotCapture(MinecraftCaptureHost { client ?: error("the client has not started") }, frames, encoderThread())
        }
        val game = lazy { MinecraftGameControl({ client }, mover, { tracer?.isActive == true }, capture) }
        control = ControlSetup.create(
            controlUrl, controlToken, profile.property.orEmpty(), game,
            { shutdown.request(it) },
            { status.emit(StatusLines.CONTROL, mapOf("error" to it)) },
        )
        control?.start()
    }

    /** The client once its first tick ran; a stop requested before that halts the still-starting JVM. */
    @Volatile var client: Minecraft? = null
        internal set

    // One thread that exits when idle: a snapshot client that never takes a screenshot holds none.
    private fun encoderThread() = ThreadPoolExecutor(1, 1, ENCODER_IDLE_SECONDS, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        Thread(it, "blockwright-screenshot-encoder").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    private const val ENCODER_IDLE_SECONDS = 5L

    private fun stopClient(): Boolean {
        val minecraft = client ?: return false
        minecraft.execute { minecraft.stop() }
        return true
    }
}
