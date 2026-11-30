package dev.blockwright.orchestrator.session

/** What a caller asks of [SessionService.create]; [username] and [profile] default to a generated name and `logic`. */
data class SessionRequest(val host: String, val port: Int, val username: String? = null, val profile: String? = null)
