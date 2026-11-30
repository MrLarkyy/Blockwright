package dev.blockwright.agent.control

import dev.blockwright.agent.Agent
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.network.chat.contents.TranslatableContents

/** Entry of the chat-listener mixin: a system message the server sent, on the client thread. */
object SystemMessages {
    /**
     * [chat] is true for a server system message (`ClientPacketListener.handleSystemChat`, `LocalPlayer.sendSystemMessage`
     * -> `addServerSystemMessage`) and false for `addClientSystemMessage`, which also lands in the chat history but
     * is unused in 26.3. The action bar goes through `handleOverlay` and never reaches this hook.
     */
    @JvmStatic
    fun received(message: Component, chat: Boolean) {
        if (!chat) return
        Agent.control?.systemMessage(line(message))
    }

    fun line(message: Component): SystemLine = SystemLine(
        text = message.string,
        key = keyOf(message),
        failure = message.style.color == TextColor.fromLegacyFormat(ChatFormatting.RED),
    )

    fun keyOf(message: Component): String? =
        CommandFeedback.firstKey(message, { it.siblings + argumentsOf(it) }, { (it.contents as? TranslatableContents)?.key })

    private fun argumentsOf(component: Component): List<Component> =
        (component.contents as? TranslatableContents)?.args?.filterIsInstance<Component>().orEmpty()
}
