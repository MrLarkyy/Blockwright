package dev.blockwright.serverrunner

/**
 * World state a scenario starts from. Every part is validated against a strict pattern, so the console commands it
 * becomes cannot carry anything else. [time] is `day`, `night`, `noon`, `midnight` or a tick count.
 */
data class ServerSetup(
    val time: String? = null,
    val weather: Weather? = null,
    val gameRules: Map<String, String> = emptyMap(),
    val gameModes: Map<String, GameMode> = emptyMap(),
    val teleports: List<TeleportTarget> = emptyList(),
) {
    init {
        time?.let { require(TIME.matches(it)) { "time is day, night, noon, midnight or up to 8 digits" } }
        gameRules.forEach { (rule, value) ->
            require(RULE.matches(rule)) { "a game rule name is lowercase letters, digits, underscores or a namespace colon" }
            require(VALUE.matches(value)) { "a game rule value is up to 16 letters, digits, underscores or dashes" }
        }
        gameModes.keys.forEach(PlayerName::require)
    }

    internal fun commands(): List<String> = buildList {
        gameRules.forEach { (rule, value) -> add("gamerule $rule $value") }
        time?.let { add("time set $it") }
        weather?.let { add("weather ${it.argument}") }
        gameModes.forEach { (player, mode) -> add("gamemode ${mode.argument} $player") }
        teleports.forEach { add(it.command()) }
    }

    private companion object {
        val TIME = Regex("day|night|noon|midnight|\\d{1,8}")
        val RULE = Regex("[a-z0-9_:]{1,64}")
        val VALUE = Regex("[A-Za-z0-9_-]{1,16}")
    }
}
