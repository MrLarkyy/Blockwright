package dev.blockwright.agent.control

import dev.blockwright.agent.Agent
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.network.chat.contents.TranslatableContents

/** Entry of the chat-listener mixin: a system message the server sent, on the client thread. */
object SystemMessages {
    /** [chat] is true for a message that goes to the chat history; the action bar takes another path in the client. */
    @JvmStatic
    fun received(message: Component, chat: Boolean) {
        if (!chat) return
        Agent.control?.systemMessage(line(message))
    }

    fun line(message: Component): SystemLine = SystemLine(
        text = message.string,
        key = CommandFeedback.firstKey(message, { it.siblings + argumentsOf(it) }, { (it.contents as? TranslatableContents)?.key }),
        failure = message.style.color == TextColor.fromLegacyFormat(ChatFormatting.RED),
    )

    private fun argumentsOf(component: Component): List<Component> =
        (component.contents as? TranslatableContents)?.args?.filterIsInstance<Component>().orEmpty()
}
