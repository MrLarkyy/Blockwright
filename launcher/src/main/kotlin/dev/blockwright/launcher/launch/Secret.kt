package dev.blockwright.launcher.launch

/** A secret value (a token); [toString] never shows it, [reveal] is for the few places that must hand it on. */
class Secret(private val value: String) {
    fun reveal(): String = value

    override fun toString(): String = "***"
}
