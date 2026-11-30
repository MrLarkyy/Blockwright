package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.pool.ClientEnd
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RefusalKeysTest {
    private fun start(key: String?) = ClientEnd(ClientEnd.Kind.START_FAILED, "text", key)

    private fun reason(end: ClientEnd, type: IdentityType) = RefusalKeys.reason(end, type)

    @Test
    fun anOfflineIdentityRefusedByAnAuthenticatingServerNeedsOnlineMode() {
        for (key in listOf("disconnect.loginFailedInfo", "disconnect.loginFailedInfo.invalidSession", "multiplayer.disconnect.unverified_username")) {
            assertEquals(EndReason.ONLINE_MODE_REQUIRED, reason(start(key), IdentityType.OFFLINE), key)
        }
    }

    @Test
    fun aMicrosoftIdentityRefusedOrRejectedIsAnAccountProblem() {
        for (key in listOf("disconnect.loginFailedInfo", "disconnect.loginFailedInfo.invalidSession", "multiplayer.disconnect.unverified_username", ClientEnd.ACCOUNT_REJECTED_KEY)) {
            assertEquals(EndReason.ACCOUNT_REJECTED, reason(start(key), IdentityType.MICROSOFT), key)
        }
    }

    @Test
    fun theAccountKeyMeansNothingForAnOfflineIdentity() {
        assertEquals(EndReason.START_FAILED, reason(start(ClientEnd.ACCOUNT_REJECTED_KEY), IdentityType.OFFLINE))
    }

    @Test
    fun otherKeysAndNoKeyKeepTheirKindsReason() {
        for (type in IdentityType.entries) {
            assertEquals(EndReason.START_FAILED, reason(start("multiplayer.disconnect.whitelist"), type))
            assertEquals(EndReason.START_FAILED, reason(start("disconnect.loginFailedInfoX"), type))
            assertEquals(EndReason.START_FAILED, reason(start(null), type))
            assertEquals(EndReason.CLIENT_CRASHED, reason(ClientEnd(ClientEnd.Kind.CRASHED), type))
            assertEquals(EndReason.RELEASED, reason(ClientEnd(ClientEnd.Kind.RELEASED), type))
        }
    }
}
