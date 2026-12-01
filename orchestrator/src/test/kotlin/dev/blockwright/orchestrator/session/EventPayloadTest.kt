package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.api.ApiJson
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EventPayloadTest {
    private fun json(payload: EventPayload): String = ApiJson.format.encodeToString(payload.toEvent(7, "s"))

    @Test
    fun sessionLifecycleEvents() {
        assertEquals("""{"seq":7,"type":"session_started","session":"s"}""", json(EventPayload.SessionStarted))
        assertEquals("""{"seq":7,"type":"session_ready","session":"s"}""", json(EventPayload.SessionReady))
        assertEquals(
            """{"seq":7,"type":"session_ended","session":"s","reason":"stopped","detail":"bye"}""",
            json(EventPayload.SessionEnded("stopped", "bye")),
        )
        assertEquals("""{"seq":7,"type":"session_ended","session":"s","reason":"stopped"}""", json(EventPayload.SessionEnded("stopped")))
    }

    @Test
    fun clientEvents() {
        assertEquals("""{"seq":7,"type":"joined","session":"s","player":"Bob"}""", json(EventPayload.Joined("Bob")))
        assertEquals(
            """{"seq":7,"type":"disconnected","session":"s","detail":"why","key":"k"}""",
            json(EventPayload.Disconnected("why", "k")),
        )
        assertEquals("""{"seq":7,"type":"screen_changed","session":"s","screen":"title"}""", json(EventPayload.ScreenChanged("title")))
        assertEquals("""{"seq":7,"type":"screen_changed","session":"s"}""", json(EventPayload.ScreenChanged()))
        assertEquals("""{"seq":7,"type":"stopping","session":"s","detail":"bye"}""", json(EventPayload.Stopping("bye")))
        assertEquals(
            """{"seq":7,"type":"system_message","session":"s","message":"hi","key":"k"}""",
            json(EventPayload.SystemMessage("hi", "k")),
        )
    }

    @Test
    fun resourcePackEvents() {
        assertEquals(
            """{"seq":7,"type":"resource_pack_offered","session":"s","pack":"p","url":"u","hash":"h","required":true,"prompt":"q"}""",
            json(EventPayload.ResourcePackOffered("p", "u", "h", true, "q")),
        )
        assertEquals(
            """{"seq":7,"type":"resource_pack_offered","session":"s","pack":"p","url":"u","hash":"h","required":false}""",
            json(EventPayload.ResourcePackOffered("p", "u", "h", false)),
        )
        assertEquals(
            """{"seq":7,"type":"resource_pack_status","session":"s","detail":"d","pack":"p","status":"loaded"}""",
            json(EventPayload.ResourcePackStatus("p", "loaded", "d")),
        )
        assertEquals("""{"seq":7,"type":"resource_pack_removed","session":"s","pack":"p"}""", json(EventPayload.ResourcePackRemoved("p")))
        assertEquals("""{"seq":7,"type":"resource_pack_removed","session":"s"}""", json(EventPayload.ResourcePackRemoved()))
    }

    @Test
    fun loadingScreenEvent() {
        assertEquals(
            """{"seq":7,"type":"loading_screen","session":"s","cause":"respawn","dimension":"a:b","previousDimension":"c:d"}""",
            json(EventPayload.LoadingScreen("respawn", "a:b", "c:d")),
        )
        assertEquals(
            """{"seq":7,"type":"loading_screen","session":"s","cause":"login","dimension":"a:b"}""",
            json(EventPayload.LoadingScreen("login", "a:b")),
        )
    }

    @Test
    fun serverTextsAreCutButReasonStatusAndCauseAreNot() {
        val long = "x".repeat(Texts.MAX_LENGTH + 50)
        val cut = "x".repeat(Texts.MAX_LENGTH)
        val ended = EventPayload.SessionEnded(long, long).toEvent(1, "s")
        assertEquals(long, ended.reason)
        assertEquals(cut, ended.detail)
        val status = EventPayload.ResourcePackStatus(long, long, long).toEvent(1, "s")
        assertEquals(long, status.status)
        assertEquals(cut, status.pack)
        assertEquals(cut, status.detail)
        val loading = EventPayload.LoadingScreen(long, long, long).toEvent(1, "s")
        assertEquals(long, loading.cause)
        assertEquals(cut, loading.dimension)
        assertEquals(cut, loading.previousDimension)
    }
}
