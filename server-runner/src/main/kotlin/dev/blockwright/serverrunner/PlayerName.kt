package dev.blockwright.serverrunner

internal object PlayerName {
    private val VALID = Regex("[A-Za-z0-9_]{3,16}")

    fun require(name: String): String {
        require(VALID.matches(name)) { "a player name is 3 to 16 letters, digits or underscores" }
        return name
    }
}
