package dev.blockwright.agent.capture

/**
 * One visible section as a screenshot sees it. [compiled] means a mesh is uploaded and drawn, [neighboursReceived] that
 * the eight surrounding chunks have arrived (with or without their light), [visibility] how far it has faded in.
 */
data class SectionState(
    val dirty: Boolean,
    val compiled: Boolean,
    val neighboursReceived: Boolean,
    val visibility: Float,
) {
    /**
     * Whether a frame drawn now would miss something of this section that is still on its way. Limit: a section already
     * meshed that is still being recompiled after a block change counts as drawn, so it can show the old mesh.
     */
    val pending: Boolean
        get() = when {
            // the game never meshes a first mesh without the neighbours, so there is nothing to wait for
            !compiled && !neighboursReceived -> false
            dirty || !compiled -> true
            else -> visibility < 1f
        }
}
