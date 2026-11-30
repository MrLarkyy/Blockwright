package dev.blockwright.orchestrator.session

/** Text the server, the client or the agent chose is cut before it is shown to an API consumer. */
internal object Texts {
    const val MAX_LENGTH = 256

    fun cut(text: String?): String? = text?.take(MAX_LENGTH)
}
