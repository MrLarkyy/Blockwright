package dev.blockwright.agent.control

import dev.blockwright.protocol.message.ErrorCode

/** A request that cannot be carried out; becomes the `error` reply with [code]. */
class ControlFailure(val code: ErrorCode, message: String) : RuntimeException(message)
