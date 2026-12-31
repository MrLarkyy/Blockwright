package dev.blockwright.protocol

import dev.blockwright.protocol.message.Attack
import dev.blockwright.protocol.message.CameraMode
import dev.blockwright.protocol.message.CameraView
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.ChunkCoord
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.FeedbackLine
import dev.blockwright.protocol.message.Suggest
import dev.blockwright.protocol.message.SuggestionEntry
import dev.blockwright.protocol.message.Suggestions
import dev.blockwright.protocol.message.SystemMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.EntityInfo
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.GetLoadedChunks
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.PackStatus
import dev.blockwright.protocol.message.ResourcePackOffered
import dev.blockwright.protocol.message.ResourcePackRemoved
import dev.blockwright.protocol.message.ResourcePackStatus
import dev.blockwright.protocol.message.ScreenChanged
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import dev.blockwright.protocol.message.ScreenshotView
import dev.blockwright.protocol.message.Stopping
import dev.blockwright.protocol.message.Use
import dev.blockwright.protocol.message.VisibleEntities
import dev.blockwright.protocol.message.Welcome
import kotlinx.serialization.descriptors.elementNames
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ProtocolCodecTest {
    private val golden: List<Pair<ControlMessage, String>> = listOf(
        Hello(0, "0.1.0", "26.3", "logic") to """{"type":"hello","version":0,"agentVersion":"0.1.0","minecraftVersion":"26.3","profile":"logic"}""",
        Welcome(0) to """{"type":"welcome","version":0}""",
        ErrorMessage(ErrorCode.NOT_IN_WORLD, "no world", 7) to """{"type":"error","code":"not_in_world","message":"no world","id":7}""",
        ErrorMessage(ErrorCode.VERSION_MISMATCH, "x") to """{"type":"error","code":"version_mismatch","message":"x"}""",
        ErrorMessage(ErrorCode.INTERNAL_ERROR, "request failed: IllegalStateException", 17) to """{"type":"error","code":"internal_error","message":"request failed: IllegalStateException","id":17}""",
        MoveTo(1, 1.5, 64.0, -2.0) to """{"type":"move_to","id":1,"x":1.5,"y":64.0,"z":-2.0,"tolerance":0.5,"timeoutTicks":200}""",
        LookAt(2, 0.0, 70.0, 5.0) to """{"type":"look_at","id":2,"x":0.0,"y":70.0,"z":5.0}""",
        Use(3) to """{"type":"use","id":3}""",
        Attack(4) to """{"type":"attack","id":4}""",
        Chat(5, "bw-hello") to """{"type":"chat","id":5,"message":"bw-hello"}""",
        Command(6, "me waves") to """{"type":"command","id":6,"command":"me waves","feedbackTicks":20}""",
        Command(6, "me waves", 0) to """{"type":"command","id":6,"command":"me waves","feedbackTicks":0}""",
        Suggest(30, "gamemode ") to """{"type":"suggest","id":30,"text":"gamemode "}""",
        CommandResult(31, CommandStatus.OK, listOf(FeedbackLine("Set own game mode", "commands.gamemode.success.self"), FeedbackLine("x"))) to
            """{"type":"command_result","id":31,"status":"ok","feedback":[{"text":"Set own game mode","key":"commands.gamemode.success.self"},{"text":"x"}]}""",
        CommandResult(32, CommandStatus.NO_FEEDBACK) to """{"type":"command_result","id":32,"status":"no_feedback","feedback":[]}""",
        Suggestions(33, 9, 0, listOf(SuggestionEntry("creative", "Creative mode"), SuggestionEntry("spectator"))) to
            """{"type":"suggestions","id":33,"start":9,"length":0,"suggestions":[{"text":"creative","tooltip":"Creative mode"},{"text":"spectator"}],"truncated":false}""",
        SystemMessage("hi", "chat.type.text") to """{"type":"system_message","text":"hi","key":"chat.type.text"}""",
        SystemMessage("hi") to """{"type":"system_message","text":"hi"}""",
        ErrorMessage(ErrorCode.NO_ANSWER, "no suggestions", 34) to """{"type":"error","code":"no_answer","message":"no suggestions","id":34}""",
        GetPlayerState(7) to """{"type":"get_player_state","id":7}""",
        GetLoadedChunks(8) to """{"type":"get_loaded_chunks","id":8}""",
        GetVisibleEntities(9) to """{"type":"get_visible_entities","id":9,"radius":64}""",
        GetCurrentScreen(10) to """{"type":"get_current_screen","id":10}""",
        Done(11) to """{"type":"done","id":11}""",
        PlayerState(12, "bot", "u-1", 1.0, 2.0, 3.0, 90.0, -5.0, 0.0, -0.5, 0.0, true, 20.0, 18, "survival", "minecraft:overworld") to
            """{"type":"player_state","id":12,"name":"bot","uuid":"u-1","x":1.0,"y":2.0,"z":3.0,"yaw":90.0,"pitch":-5.0,"vx":0.0,"vy":-0.5,"vz":0.0,"onGround":true,"health":20.0,"food":18,"gameMode":"survival","dimension":"minecraft:overworld"}""",
        LoadedChunks(13, listOf(ChunkCoord(0, -1))) to """{"type":"loaded_chunks","id":13,"chunks":[{"x":0,"z":-1}]}""",
        VisibleEntities(14, listOf(EntityInfo(5, "minecraft:cow", "u-2", "Cow", 1.0, 2.0, 3.0))) to
            """{"type":"visible_entities","id":14,"entities":[{"id":5,"type":"minecraft:cow","uuid":"u-2","name":"Cow","x":1.0,"y":2.0,"z":3.0}]}""",
        CurrentScreen(15, "TitleScreen", "Title") to """{"type":"current_screen","id":15,"screen":"TitleScreen","title":"Title"}""",
        CurrentScreen(16) to """{"type":"current_screen","id":16}""",
        Joined("bot") to """{"type":"joined","player":"bot"}""",
        Disconnected("kicked") to """{"type":"disconnected","reason":"kicked"}""",
        Disconnected("no auth", "disconnect.loginFailedInfo") to """{"type":"disconnected","reason":"no auth","key":"disconnect.loginFailedInfo"}""",
        ScreenChanged("InventoryScreen") to """{"type":"screen_changed","screen":"InventoryScreen"}""",
        ScreenChanged() to """{"type":"screen_changed"}""",
        ResourcePackOffered(PACK, "https://example.test/p.zip", "0123456789abcdef0123456789abcdef01234567", true, "Please") to
            """{"type":"resource_pack_offered","id":"$PACK","url":"https://example.test/p.zip","hash":"0123456789abcdef0123456789abcdef01234567","required":true,"prompt":"Please"}""",
        ResourcePackOffered(PACK, "https://example.test/p.zip", "", false) to
            """{"type":"resource_pack_offered","id":"$PACK","url":"https://example.test/p.zip","hash":"","required":false}""",
        ResourcePackStatus(PACK, PackStatus.ACCEPTED) to """{"type":"resource_pack_status","id":"$PACK","status":"accepted"}""",
        ResourcePackStatus(PACK, PackStatus.FAILED_DOWNLOAD, "hash_mismatch") to
            """{"type":"resource_pack_status","id":"$PACK","status":"failed_download","reason":"hash_mismatch"}""",
        ResourcePackStatus(PACK, PackStatus.SUCCESSFULLY_LOADED) to """{"type":"resource_pack_status","id":"$PACK","status":"successfully_loaded"}""",
        ResourcePackRemoved(PACK) to """{"type":"resource_pack_removed","id":"$PACK"}""",
        ResourcePackRemoved() to """{"type":"resource_pack_removed"}""",
        LevelLoading(LevelTrigger.LOGIN, "minecraft:overworld") to
            """{"type":"level_loading","trigger":"login","dimension":"minecraft:overworld","dead":false}""",
        LevelLoading(LevelTrigger.RESPAWN, "minecraft:overworld", "minecraft:the_nether", true) to
            """{"type":"level_loading","trigger":"respawn","dimension":"minecraft:overworld","previousDimension":"minecraft:the_nether","dead":true}""",
        Stopping("control-closed") to """{"type":"stopping","reason":"control-closed"}""",
        Screenshot(40) to """{"type":"screenshot","id":40,"width":854,"height":480,"view":{"hud":false,"tabList":false,"screen":true}}""",
        Screenshot(41, 640, 480, ScreenshotView(hud = true, tabList = true, guiScale = 2, tooltipSlot = 13)) to
            """{"type":"screenshot","id":41,"width":640,"height":480,"view":{"hud":true,"tabList":true,"screen":true,"guiScale":2,"tooltipSlot":13}}""",
        Screenshot(44, camera = CameraView(CameraMode.THIRD_PERSON_FRONT, fov = 90f)) to
            """{"type":"screenshot","id":44,"width":854,"height":480,"view":{"hud":false,"tabList":false,"screen":true},"camera":{"mode":"third_person_front","relative":false,"fov":90.0}}""",
        Screenshot(45, camera = CameraView(CameraMode.FREE, 1.5, 64.0, -2.0, true, 90f, -30f, 15f)) to
            """{"type":"screenshot","id":45,"width":854,"height":480,"view":{"hud":false,"tabList":false,"screen":true},"camera":{"mode":"free","x":1.5,"y":64.0,"z":-2.0,"relative":true,"yaw":90.0,"pitch":-30.0,"roll":15.0}}""",
        // the limits of the camera and of the gui scale are themselves accepted
        Screenshot(47, camera = CameraView(CameraMode.FREE, 256.0, -256.0, 256.0, true, -360f, 90f, -180f, 10f)) to
            """{"type":"screenshot","id":47,"width":854,"height":480,"view":{"hud":false,"tabList":false,"screen":true},"camera":{"mode":"free","x":256.0,"y":-256.0,"z":256.0,"relative":true,"yaw":-360.0,"pitch":90.0,"roll":-180.0,"fov":10.0}}""",
        Screenshot(48, camera = CameraView(CameraMode.FREE, 30_000_000.0, 0.0, -30_000_000.0)) to
            """{"type":"screenshot","id":48,"width":854,"height":480,"view":{"hud":false,"tabList":false,"screen":true},"camera":{"mode":"free","x":3.0E7,"y":0.0,"z":-3.0E7,"relative":false}}""",
        Screenshot(49, 16, 16, ScreenshotView(guiScale = 1), CameraView(CameraMode.THIRD_PERSON_BACK, fov = 150f)) to
            """{"type":"screenshot","id":49,"width":16,"height":16,"view":{"hud":false,"tabList":false,"screen":true,"guiScale":1},"camera":{"mode":"third_person_back","relative":false,"fov":150.0}}""",
        ErrorMessage(ErrorCode.CAMERA_UNAVAILABLE, "the camera is inside a block", 46) to
            """{"type":"error","code":"camera_unavailable","message":"the camera is inside a block","id":46}""",
        ScreenshotTaken(41, 640, 360, 1234, 3, 17, true) to
            """{"type":"screenshot_taken","id":41,"width":640,"height":360,"bytes":1234,"frames":3,"framesTotal":17,"complete":true}""",
        ErrorMessage(ErrorCode.UNSUPPORTED, "screenshots need the snapshot profile", 42) to
            """{"type":"error","code":"unsupported","message":"screenshots need the snapshot profile","id":42}""",
        ErrorMessage(ErrorCode.NO_TOOLTIP, "the slot is empty", 43) to
            """{"type":"error","code":"no_tooltip","message":"the slot is empty","id":43}""",
    )

    @Test
    fun `every message encodes to its golden JSON and decodes back`() {
        golden.forEach { (message, json) ->
            assertEquals(json, ProtocolCodec.encode(message), "encode ${message::class.simpleName}")
            assertEquals(Decoded.Message(message), ProtocolCodec.decode(json), "decode ${message::class.simpleName}")
        }
    }

    @Test
    fun `defaults apply when optional fields are absent`() {
        assertEquals(Decoded.Message(Screenshot(3)), ProtocolCodec.decode("""{"type":"screenshot","id":3}"""))
        assertEquals(Decoded.Message(MoveTo(1, 0.0, 0.0, 0.0)), ProtocolCodec.decode("""{"type":"move_to","id":1,"x":0,"y":0,"z":0}"""))
        assertEquals(Decoded.Message(GetVisibleEntities(2)), ProtocolCodec.decode("""{"type":"get_visible_entities","id":2}"""))
    }

    @Test
    fun `an unknown type is reported with its id`() {
        assertEquals(Decoded.Unknown("fly", 99), ProtocolCodec.decode("""{"type":"fly","id":99}"""))
        assertEquals(Decoded.Unknown("fly", null), ProtocolCodec.decode("""{"type":"fly"}"""))
    }

    @Test
    fun `malformed frames are reported with the id when readable`() {
        assertInstanceOf(Decoded.Malformed::class.java, ProtocolCodec.decode("not json"))
        assertInstanceOf(Decoded.Malformed::class.java, ProtocolCodec.decode("[1]"))
        assertInstanceOf(Decoded.Malformed::class.java, ProtocolCodec.decode("""{"id":3}"""))
        assertEquals(3L, (ProtocolCodec.decode("""{"type":"chat","id":3}""") as Decoded.Malformed).id)
        assertEquals(4L, (ProtocolCodec.decode("""{"type":"use","id":4,"extra":1}""") as Decoded.Malformed).id)
        assertInstanceOf(Decoded.Malformed::class.java, ProtocolCodec.decode("""{"type":"use","id":"x"}"""))
        assertInstanceOf(Decoded.Malformed::class.java, ProtocolCodec.decode("""{"type":"error","code":"nope","message":"m"}"""))
    }

    @Test
    fun `values out of bounds are invalid`() {
        listOf(
            """{"type":"chat","id":1,"message":""}""",
            """{"type":"chat","id":1,"message":"/op me"}""",
            """{"type":"chat","id":1,"message":"a\nb"}""",
            """{"type":"command","id":1,"command":"/me x"}""",
            """{"type":"command","id":1,"command":"me x","feedbackTicks":-1}""",
            """{"type":"command","id":1,"command":"me x","feedbackTicks":201}""",
            """{"type":"suggest","id":1,"text":"${"x".repeat(257)}"}""",
            """{"type":"suggest","id":1,"text":"/gamemode"}""",
            """{"type":"suggest","id":1,"text":"a\u0007b"}""",
            """{"type":"suggestions","id":1,"start":-1,"length":0,"suggestions":[]}""",
            """{"type":"get_visible_entities","id":1,"radius":0}""",
            """{"type":"get_visible_entities","id":1,"radius":129}""",
            """{"type":"move_to","id":1,"x":1e9,"y":0,"z":0}""",
            """{"type":"move_to","id":1,"x":0,"y":0,"z":0,"tolerance":0}""",
            """{"type":"move_to","id":1,"x":0,"y":0,"z":0,"timeoutTicks":0}""",
            """{"type":"look_at","id":1,"x":0,"y":0,"z":1e40}""",
            """{"type":"screenshot","id":1,"width":15,"height":480}""",
            """{"type":"screenshot","id":1,"width":854,"height":15}""",
            """{"type":"screenshot","id":1,"width":3841,"height":480}""",
            """{"type":"screenshot","id":1,"width":854,"height":2161}""",
            """{"type":"screenshot","id":1,"view":{"tabList":true}}""",
        ).forEach { json ->
            val decoded = ProtocolCodec.decode(json)
            assertEquals(1L, (decoded as? Decoded.Invalid)?.id, json)
        }
    }

    @Test
    fun `a message longer than the limit cannot be built`() {
        assertThrows<IllegalArgumentException> { Chat(1, "x".repeat(257)) }
        Chat(1, "x".repeat(256))
    }

    @Test
    fun `feedback and suggestions are bounded`() {
        assertThrows<IllegalArgumentException> { CommandResult(1, CommandStatus.OK, List(33) { FeedbackLine("l") }) }
        CommandResult(1, CommandStatus.OK, List(32) { FeedbackLine("l") })
        assertThrows<IllegalArgumentException> { FeedbackLine("x".repeat(257)) }
        assertThrows<IllegalArgumentException> { SuggestionEntry("x".repeat(129)) }
        assertThrows<IllegalArgumentException> { Suggestions(1, 0, 0, List(129) { SuggestionEntry("s") }) }
        assertThrows<IllegalArgumentException> { Command(1, "me x", 201) }
        Suggest(1, "")
    }

    @Test
    fun `level loading dimension ids are bounded`() {
        assertThrows<IllegalArgumentException> { LevelLoading(LevelTrigger.LOGIN, "") }
        assertThrows<IllegalArgumentException> { LevelLoading(LevelTrigger.LOGIN, "x".repeat(129)) }
        assertThrows<IllegalArgumentException> { LevelLoading(LevelTrigger.RESPAWN, "a:b", "x".repeat(129)) }
        LevelLoading(LevelTrigger.RESPAWN, "x".repeat(128), "y".repeat(128))
        assertInstanceOf(
            Decoded.Malformed::class.java,
            ProtocolCodec.decode("""{"type":"level_loading","trigger":"teleport","dimension":"a:b","dead":false}"""),
        )
    }

    @Test
    fun `resource pack events reject a bad id, status, reason or length`() {
        val big = "x".repeat(257)
        listOf(
            """{"type":"resource_pack_status","id":"${PACK.uppercase()}","status":"accepted"}""",
            """{"type":"resource_pack_status","id":"not-a-uuid","status":"accepted"}""",
            """{"type":"resource_pack_status","id":"$PACK","status":"failed_download","reason":"Hash_Mismatch"}""",
            """{"type":"resource_pack_status","id":"$PACK","status":"failed_download","reason":""}""",
            """{"type":"resource_pack_status","id":"$PACK","status":"failed_download","reason":"${"a".repeat(65)}"}""",
            """{"type":"resource_pack_offered","id":"$PACK","url":"$big","hash":"","required":false}""",
            """{"type":"resource_pack_offered","id":"$PACK","url":"u","hash":"${"a".repeat(65)}","required":false}""",
            """{"type":"resource_pack_offered","id":"$PACK","url":"u","hash":"","required":false,"prompt":"$big"}""",
            """{"type":"resource_pack_removed","id":"1-2-3-4-5"}""",
        ).forEach { json -> assertInstanceOf(Decoded.Invalid::class.java, ProtocolCodec.decode(json), json) }
        assertInstanceOf(Decoded.Malformed::class.java, ProtocolCodec.decode("""{"type":"resource_pack_status","id":"$PACK","status":"bogus"}"""))
    }

    @Test
    fun `the resource pack policy parses its wire names and refuses others`() {
        ResourcePackPolicy.entries.forEach { assertEquals(it, ResourcePackPolicy.parse(it.wire)) }
        assertEquals(listOf("accept", "decline", "fail_download", "timeout"), ResourcePackPolicy.entries.map { it.wire })
        assertThrows<IllegalArgumentException> { ResourcePackPolicy.parse("bogus") }
        assertThrows<IllegalArgumentException> { ResourcePackPolicy.parse("") }
    }

    @Test
    fun `no message type is missing from the codec`() {
        val registered = ControlMessage.serializer().descriptor.getElementDescriptor(1).elementNames.toSet()
        val covered = golden.map { Regex("\"type\":\"([a-z_]+)\"").find(it.second)!!.groupValues[1] }.toSet()
        assertEquals(registered, covered)
    }

    private companion object {
        const val PACK = "5f3c1f0e-8b0a-4d3e-9a57-0c2f7a6d1b42"
    }
}
