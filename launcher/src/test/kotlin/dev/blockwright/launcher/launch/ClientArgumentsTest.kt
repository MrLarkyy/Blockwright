package dev.blockwright.launcher.launch

import dev.blockwright.launcher.launch.fabric.FabricRuntime
import dev.blockwright.launcher.platform.Platform
import dev.blockwright.launcher.platform.RuleEvaluator
import dev.blockwright.protocol.ResourcePackPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URI
import java.nio.file.Path
import java.util.UUID

class ClientArgumentsTest {
    @TempDir lateinit var root: Path

    private fun build(profile: LaunchProfile = LaunchProfile.LOGIC, username: String = "bwlogic", trace: TraceRequest? = null, control: ControlEndpoint? = null, online: OnlineAccess? = null, policy: ResourcePackPolicy = ResourcePackPolicy.ACCEPT): List<String> {
        val version = LaunchFixtures.version(root)
        val config = ClientLaunchConfig(version, root.resolve("agent.jar"), profile, "127.0.0.1", 25565, username, root.resolve("out"), trace = trace, control = control, online = online, resourcePackPolicy = policy)
        val inputs = ClientArguments.Inputs(config, listOf(root.resolve("fabric.jar")) + version.classpath, root.resolve("game"), root.resolve("natives"), root.resolve("assets"), root.resolve("libraries"), 4242, TOKEN)
        return ClientArguments(RuleEvaluator(Platform("linux", "x86_64", "6.8"))).build(inputs)
    }

    @Test
    fun profileFlagsAndAgentPropertiesComeBeforeTheKnotMainClass() {
        val args = build()
        val main = args.indexOf(FabricRuntime.MAIN_CLASS)
        assertTrue(main > 0)
        val jvm = args.subList(0, main)
        assertTrue(jvm.containsAll(LaunchProfile.LOGIC.jvmFlags))
        assertTrue("-Dblockwright.profile=logic" in jvm)
        assertTrue("-Dblockwright.parentPid=4242" in jvm)
        assertTrue("-Dblockwright.statusToken=$TOKEN" in jvm)
        assertTrue("-Dfabric.addMods=${root.resolve("agent.jar").toAbsolutePath()}" in jvm)
        assertEquals(listOf(root.resolve("fabric.jar"), root.resolve("libraries/a.jar"), root.resolve("versions/client.jar")).joinToString(File.pathSeparator), jvm[jvm.indexOf("-cp") + 1])
    }

    @Test
    fun mojangServicesPointAtLoopbackAndTheTokenIsNotASecret() {
        val args = build()
        assertTrue("-Dminecraft.api.discovery.host=http://127.0.0.1:9/minecraft/client" in args)
        assertEquals("0", args[args.indexOf("--accessToken") + 1])
        assertEquals("1d98c4a4bc0a3c13b4f38e5a7a6ca9dc".length, args[args.indexOf("--uuid") + 1].length)
    }

    @Test
    fun joinsTheServerByQuickPlayWithTheForcedBackend() {
        val args = build()
        assertEquals("127.0.0.1:25565", args[args.indexOf("--quickPlayMultiplayer") + 1])
        assertEquals(listOf("--graphicsBackend", "opengl"), args.takeLast(2))
        assertFalse("--demo" in args)
    }

    @Test
    fun referenceRunsTheAgentWithCutsOff() {
        val args = build(LaunchProfile.REFERENCE)
        assertTrue("-Dblockwright.profile=reference" in args)
        assertFalse("-Djava.awt.headless=true" in args)
    }

    @Test
    fun aTraceRequestReachesTheAgent() {
        val args = build(trace = TraceRequest(root.resolve("t.txt")))
        assertTrue("-Dblockwright.trace.out=${root.resolve("t.txt").toAbsolutePath()}" in args)
        assertTrue("-Dblockwright.trace.script=walk-jump-strafe" in args)
        assertFalse(build().any { it.startsWith("-Dblockwright.trace") })
    }

    @Test
    fun theControlUrlIsPassedOnlyWhenConfiguredAndNeverTheToken() {
        val token = ControlEndpoint.newToken()
        val args = build(control = ControlEndpoint(URI("ws://127.0.0.1:4711/agent"), token))
        assertTrue("-Dblockwright.control.url=ws://127.0.0.1:4711/agent" in args)
        assertTrue(args.none { token in it })
        assertFalse(build().any { it.startsWith("-Dblockwright.control") })
    }

    @Test
    fun theResourcePackPolicyDefaultsToAcceptAndReachesTheAgent() {
        assertTrue("-Dblockwright.resourcePackPolicy=accept" in build())
        assertTrue("-Dblockwright.resourcePackPolicy=decline" in build(policy = ResourcePackPolicy.DECLINE))
        assertEquals(1, build(policy = ResourcePackPolicy.FAIL_DOWNLOAD).count { it.startsWith("-Dblockwright.resourcePackPolicy=") })
    }

    @Test
    fun anOfflineClientSaysSoAndKeepsTheUnreachableDiscoveryHost() {
        val args = build()
        assertTrue("-Dblockwright.identity=offline" in args)
        assertTrue("-Dminecraft.api.discovery.host=http://127.0.0.1:9/minecraft/client" in args)
        assertEquals("legacy", args[args.indexOf("--userType") + 1])
    }

    @Test
    fun aMicrosoftClientKeepsThePlaceholderTokenAndItsOwnIdentity() {
        val canary = "token-canary-77"
        val uuid = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef")
        val args = build(username = "Steve_01", online = OnlineAccess(uuid, Secret(canary)))

        assertTrue("-Dblockwright.identity=microsoft" in args)
        assertEquals("0", args[args.indexOf("--accessToken") + 1])
        assertEquals("msa", args[args.indexOf("--userType") + 1])
        assertEquals("0123456789abcdef0123456789abcdef", args[args.indexOf("--uuid") + 1])
        assertTrue(args.none { canary in it })
        assertTrue(args.none { it.startsWith("-Dminecraft.api.discovery.host") })
    }

    @Test
    fun aLoopbackServicesUrlOverridesTheDiscoveryHostForOnlineClients() {
        val online = OnlineAccess(UUID.randomUUID(), Secret("t"), "http://127.0.0.1:5555")
        assertTrue("-Dminecraft.api.discovery.host=http://127.0.0.1:5555" in build(username = "Steve_01", online = online))
        assertThrows<IllegalArgumentException> { OnlineAccess(UUID.randomUUID(), Secret("t"), "https://example.org") }
    }

    @Test
    fun theTokenTypesNeverShowTheirSecret() {
        assertEquals("***", Secret("canary").toString())
        assertFalse("canary" in OnlineAccess(UUID.randomUUID(), Secret("canary")).toString())
    }

    @Test
    fun anInvalidUsernameNeverReachesTheCommandLine() {
        assertThrows<LaunchException> { build(username = "bad name\n-Dx=y") }
    }

    private companion object {
        const val TOKEN = "0123456789abcdef0123456789abcdef"
    }
}
