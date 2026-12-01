package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.api.ApiJson
import dev.blockwright.orchestrator.session.IdentityRequest
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CreateSessionBodyTest {
    private val server = """"server":{"host":"127.0.0.1","port":25565}"""

    private fun parse(extra: String) = ApiJson.format.decodeFromString<CreateSessionBody>("{$server$extra}")

    private fun invalid(extra: String) {
        assertThrows<IllegalArgumentException> { parse(extra).toRequest() }
    }

    @Test
    fun usernameAloneIsUnchanged() {
        val request = parse(""","username":"bot_1"""").toRequest()

        assertEquals("bot_1", request.username)
        assertNull(request.identity)
    }

    @Test
    fun theThreeIdentityKindsMapToTheirRequests() {
        assertEquals(IdentityRequest.OfflineName("bot_1"), parse(""","identity":{"type":"offline","name":"bot_1"}""").toRequest().identity)
        assertEquals(IdentityRequest.OfflinePool("bot"), parse(""","identity":{"type":"offline","pool":"bot"}""").toRequest().identity)
        assertEquals(IdentityRequest.MicrosoftAccount("Notch"), parse(""","identity":{"type":"microsoft","account":"Notch"}""").toRequest().identity)
    }

    @Test
    fun theResourcePackPolicyIsPassedOnAndAbsentByDefault() {
        assertEquals("decline", parse(""","resourcePackPolicy":"decline"""").toRequest().resourcePackPolicy)
        assertNull(parse("").toRequest().resourcePackPolicy)
    }

    @Test
    fun usernameTogetherWithIdentityIsInvalid() {
        invalid(""","username":"a_b","identity":{"type":"offline","pool":"bot"}""")
    }

    @Test
    fun aTypeThatDoesNotMatchItsFieldIsInvalid() {
        invalid(""","identity":{"type":"offline","account":"Notch"}""")
        invalid(""","identity":{"type":"microsoft","name":"bot_1"}""")
        invalid(""","identity":{"type":"microsoft","pool":"bot"}""")
        invalid(""","identity":{"type":"online","name":"bot_1"}""")
    }

    @Test
    fun noFieldOrSeveralFieldsAreInvalid() {
        invalid(""","identity":{"type":"offline"}""")
        invalid(""","identity":{"type":"offline","name":"bot_1","pool":"bot"}""")
        invalid(""","identity":{"type":"microsoft","account":"Notch","name":"bot_1"}""")
    }

    @Test
    fun anUnknownIdentityFieldOrAMissingTypeIsRefusedByTheParser() {
        assertThrows<SerializationException> { parse(""","identity":{"type":"offline","name":"bot_1","skin":"x"}""") }
        assertThrows<SerializationException> { parse(""","identity":{"name":"bot_1"}""") }
    }
}
