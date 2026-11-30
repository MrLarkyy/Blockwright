package dev.blockwright.serverrunner

/**
 * The command storage behaviour of a vanilla server, enough for [ServerConsole]: `execute store` records success
 * and result, a command that does not parse leaves the reset marker. Commands: any containing `fail` reports failure,
 * `nonsense...` does not parse, `huge` answers 70000 characters, `time query daytime` returns 1000, the rest succeed.
 */
class FakeConsoleHandler : (String) -> String {
    private var success = -1
    private var result = 0

    @Synchronized
    override fun invoke(command: String): String = when {
        command.startsWith("data merge storage blockwright:console") -> {
            success = -1
            result = 0
            "Modified storage blockwright:console"
        }
        command.startsWith(WRAP) -> wrapped(command.removePrefix(WRAP))
        command == "data get storage blockwright:console" ->
            "Storage blockwright:console has the following contents: {s: ${success}b, r: $result}"
        else -> "Unknown or incomplete command"
    }

    private fun wrapped(inner: String): String = when {
        inner.startsWith("nonsense") -> "Unknown or incomplete command, see below for error"
        inner.contains("fail") -> {
            success = 0
            "That did not work"
        }
        inner == "huge" -> {
            success = 1
            "x".repeat(70_000)
        }
        inner == "time query daytime" -> {
            success = 1
            result = 1000
            "The time is 1000"
        }
        else -> {
            success = 1
            "ok: $inner"
        }
    }

    private companion object {
        const val WRAP = "execute store success storage blockwright:console s byte 1 store result storage blockwright:console r int 1 run "
    }
}
