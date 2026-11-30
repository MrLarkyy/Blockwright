package dev.blockwright.agent.control

import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.FeedbackLine

/**
 * Turns the system messages seen while a command was pending into its verdict. The server sends no "command finished",
 * so the verdict is a reading of the text: Paper and vanilla hide commands the player may not use from the command tree
 * and answer them as unknown, which is why a root missing from the tree means `no_permission`, while a typo of a
 * visible command's arguments is `invalid_syntax`. A mistyped root also looks like a hidden command.
 */
object CommandFeedback {
    private const val MAX_LINES = 32
    private const val MAX_NODES = 16
    private const val UNKNOWN_COMMAND = "command.unknown.command"
    private val PARSE_ERRORS = setOf(UNKNOWN_COMMAND, "command.unknown.argument", "command.expected.separator")
    private const val BUKKIT_PERMISSION = "do not have permission"

    fun result(id: Long, rootInTree: Boolean, lines: List<SystemLine>): CommandResult =
        CommandResult(id, status(rootInTree, lines), lines.take(MAX_LINES).map(::feedbackLine))

    fun root(command: String): String = command.substringBefore(' ')

    private fun status(rootInTree: Boolean, lines: List<SystemLine>): CommandStatus {
        val keys = lines.mapNotNull { it.key }
        return when {
            lines.isEmpty() -> CommandStatus.NO_FEEDBACK
            UNKNOWN_COMMAND in keys && !rootInTree -> CommandStatus.NO_PERMISSION
            lines.any { BUKKIT_PERMISSION in it.text } -> CommandStatus.NO_PERMISSION
            rootInTree && keys.any { it in PARSE_ERRORS } -> CommandStatus.INVALID_SYNTAX
            lines.first().failure -> CommandStatus.FAILED
            else -> CommandStatus.OK
        }
    }

    private fun feedbackLine(line: SystemLine) =
        FeedbackLine(ControlText.cap(line.text), line.key?.let { ControlText.cap(it) })

    /** First translation key found breadth-first within [MAX_NODES] nodes, so a hostile deep message costs nothing. */
    fun <T> firstKey(root: T, children: (T) -> List<T>, key: (T) -> String?): String? {
        val queue = ArrayDeque<T>().apply { add(root) }
        var seen = 0
        while (queue.isNotEmpty() && seen++ < MAX_NODES) {
            val node = queue.removeFirst()
            key(node)?.let { return it }
            queue.addAll(children(node))
        }
        return null
    }
}
