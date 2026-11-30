package dev.blockwright.agent

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class AccessTokenArgsTest {
    private val args = arrayOf("--username", "Bot", "--accessToken", "0", "--userType", "msa")

    @Test
    fun `a microsoft identity with a token replaces the value after the flag`() {
        val result = AccessTokenArgs.apply(args, "secret", AgentIdentity.MICROSOFT)
        assertArrayEquals(arrayOf("--username", "Bot", "--accessToken", "secret", "--userType", "msa"), result)
        assertArrayEquals(arrayOf("--username", "Bot", "--accessToken", "0", "--userType", "msa"), args)
    }

    @Test
    fun `without a token or for another identity the arguments stay`() {
        assertSame(args, AccessTokenArgs.apply(args, null, AgentIdentity.MICROSOFT))
        assertSame(args, AccessTokenArgs.apply(args, "", AgentIdentity.MICROSOFT))
        assertSame(args, AccessTokenArgs.apply(args, "secret", AgentIdentity.OFFLINE))
        assertSame(args, AccessTokenArgs.apply(args, "secret", AgentIdentity.UNSET))
    }

    @Test
    fun `a missing or trailing flag leaves the arguments untouched`() {
        val without = arrayOf("--username", "Bot")
        val trailing = arrayOf("--username", "Bot", "--accessToken")
        assertSame(without, AccessTokenArgs.apply(without, "secret", AgentIdentity.MICROSOFT))
        assertSame(trailing, AccessTokenArgs.apply(trailing, "secret", AgentIdentity.MICROSOFT))
    }
}
