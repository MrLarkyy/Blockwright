package dev.blockwright.protocol

import dev.blockwright.protocol.message.Attack
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.ChunkCoord
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.ControlMessage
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
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.ScreenChanged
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
        Command(6, "me waves") to """{"type":"command","id":6,"command":"me waves"}""",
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
        ScreenChanged("InventoryScreen") to """{"type":"screen_changed","screen":"InventoryScreen"}""",
        ScreenChanged() to """{"type":"screen_changed"}""",
        Stopping("control-closed") to """{"type":"stopping","reason":"control-closed"}""",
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
            """{"type":"get_visible_entities","id":1,"radius":0}""",
            """{"type":"get_visible_entities","id":1,"radius":129}""",
            """{"type":"move_to","id":1,"x":1e9,"y":0,"z":0}""",
            """{"type":"move_to","id":1,"x":0,"y":0,"z":0,"tolerance":0}""",
            """{"type":"move_to","id":1,"x":0,"y":0,"z":0,"timeoutTicks":0}""",
            """{"type":"look_at","id":1,"x":0,"y":0,"z":1e40}""",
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
    fun `no message type is missing from the codec`() {
        val registered = ControlMessage.serializer().descriptor.getElementDescriptor(1).elementNames.toSet()
        val covered = golden.map { Regex("\"type\":\"([a-z_]+)\"").find(it.second)!!.groupValues[1] }.toSet()
        assertEquals(registered, covered)
    }
}
