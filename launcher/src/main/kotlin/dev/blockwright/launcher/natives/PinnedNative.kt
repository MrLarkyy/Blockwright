package dev.blockwright.launcher.natives

import kotlinx.serialization.Serializable

/** One jar of `linux-arm64-natives.json`; [coordinates] are `group:module:version` without the classifier. */
@Serializable
data class PinnedNative(val coordinates: String, val path: String, val url: String, val sha1: String, val size: Long)
