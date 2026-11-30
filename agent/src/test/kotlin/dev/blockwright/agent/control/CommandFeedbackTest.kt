package dev.blockwright.agent.control

import dev.blockwright.protocol.message.CommandStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CommandFeedbackTest {
    private fun status(rootInTree: Boolean, vararg lines: SystemLine) = CommandFeedback.result(1, rootInTree, lines.toList()).status

    @Test
    fun `no message is no_feedback`() {
        assertEquals(CommandStatus.NO_FEEDBACK, status(true))
    }

    @Test
    fun `plain feedback is ok`() {
        assertEquals(CommandStatus.OK, status(true, SystemLine("Set own game mode to Creative", "commands.gamemode.success.self")))
    }

    @Test
    fun `a red first line is failed`() {
        assertEquals(CommandStatus.FAILED, status(true, SystemLine("No entity was found", "argument.entity.notfound.entity", failure = true)))
    }

    @Test
    fun `an unknown command whose root is not in the tree is no_permission`() {
        assertEquals(CommandStatus.NO_PERMISSION, status(false, SystemLine("Unknown or incomplete command", "command.unknown.command", true)))
    }

    @Test
    fun `bukkit permission text is no_permission even with the root in the tree`() {
        val text = "I'm sorry, but you do not have permission to perform this command."
        assertEquals(CommandStatus.NO_PERMISSION, status(true, SystemLine(text, failure = true)))
    }

    @Test
    fun `a parse error with the root in the tree is invalid_syntax`() {
        assertEquals(
            CommandStatus.INVALID_SYNTAX,
            status(true, SystemLine("Incorrect argument for command", "command.unknown.argument", true), SystemLine("gamemode<--[HERE]", "command.context.here")),
        )
        assertEquals(CommandStatus.INVALID_SYNTAX, status(true, SystemLine("Unknown or incomplete command", "command.unknown.command", true)))
    }

    @Test
    fun `an unknown command with a root not in the tree and no key is failed`() {
        assertEquals(CommandStatus.FAILED, status(false, SystemLine("Nothing", failure = true)))
    }

    @Test
    fun `at most 32 lines are kept`() {
        val result = CommandFeedback.result(1, true, List(33) { SystemLine("line $it") })
        assertEquals(32, result.feedback.size)
        assertEquals("line 31", result.feedback.last().text)
    }

    @Test
    fun `long text and keys are cut to 256 characters`() {
        val result = CommandFeedback.result(1, true, listOf(SystemLine("x".repeat(300), "k".repeat(300))))
        assertEquals(256, result.feedback.single().text.length)
        assertEquals(256, result.feedback.single().key!!.length)
    }

    @Test
    fun `the first key is found in a nested argument but not beyond 16 nodes`() {
        class Node(val key: String? = null, val children: List<Node> = emptyList())
        val nested = Node(null, listOf(Node(null, listOf(Node("deep.key"))), Node("shallow.key")))
        assertEquals("shallow.key", CommandFeedback.firstKey(nested, { it.children }, { it.key }))
        val chain = (1..20).fold(Node("too.deep")) { child, _ -> Node(null, listOf(child)) }
        assertEquals(null, CommandFeedback.firstKey(chain, { it.children }, { it.key }))
    }

    @Test
    fun `the root literal is the first word`() {
        assertEquals("gamemode", CommandFeedback.root("gamemode creative"))
        assertEquals("time", CommandFeedback.root("time"))
    }
}
