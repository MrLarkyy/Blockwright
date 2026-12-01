package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent

/** Watches the events of a run and names what it counts as a defect. One instance judges one run. */
interface Detector {
    val name: String

    /** A [Finding] when [event] is a defect, else null. */
    fun observe(event: ApiEvent): Finding?
}
