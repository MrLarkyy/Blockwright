package dev.blockwright.orchestrator.session

/** A request the session layer cannot serve; the API turns each case into its documented status. */
sealed class SessionException(message: String) : RuntimeException(message) {
    class NotFound(id: String) : SessionException("no session '${id.take(Texts.MAX_LENGTH)}'")

    class NotReady(id: String) : SessionException("session '$id' has not joined the server yet")

    class Ended(id: String) : SessionException("session '$id' has ended")

    class IdentityInUse(message: String) : SessionException(message)

    class UnsupportedProfile(id: String, profile: String) : SessionException("session '$id' runs the '$profile' profile, which cannot take screenshots")

    class UnsupportedFormat(message: String) : SessionException(message)

    /** The client reported success but left something unusable behind. */
    class AgentFailed(message: String) : SessionException(message)
}
