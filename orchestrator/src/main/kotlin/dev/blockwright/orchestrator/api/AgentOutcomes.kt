package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.AgentOutcome
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.ErrorCode

/** The reply of type [T], or the [ApiError] the agent's failure or silence stands for. */
internal inline fun <reified T : AgentReply> AgentOutcome.expect(): T = when (this) {
    is AgentOutcome.Replied -> reply as? T ?: throw ApiError(ApiErrorCode.AGENT_ERROR, "the client answered with an unexpected message")
    is AgentOutcome.Failed -> throw ApiError(agentCode(code), message)
    AgentOutcome.TimedOut -> throw ApiError(ApiErrorCode.AGENT_TIMEOUT, "the client did not answer in time")
}

@PublishedApi
internal fun agentCode(code: ErrorCode): ApiErrorCode = when (code) {
    ErrorCode.NOT_IN_WORLD -> ApiErrorCode.NOT_IN_WORLD
    ErrorCode.BUSY -> ApiErrorCode.BUSY
    ErrorCode.NO_TOOLTIP -> ApiErrorCode.NO_TOOLTIP
    ErrorCode.CAMERA_UNAVAILABLE -> ApiErrorCode.CAMERA_UNAVAILABLE
    ErrorCode.UNSUPPORTED -> ApiErrorCode.UNSUPPORTED_PROFILE
    ErrorCode.MOVE_FAILED -> ApiErrorCode.MOVE_FAILED
    ErrorCode.NO_ANSWER -> ApiErrorCode.AGENT_TIMEOUT
    else -> ApiErrorCode.AGENT_ERROR
}
