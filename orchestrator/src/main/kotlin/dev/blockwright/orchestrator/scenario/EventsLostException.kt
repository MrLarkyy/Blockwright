package dev.blockwright.orchestrator.scenario

/** The event stream of a run fell behind and was cut off, so the run can no longer be judged. */
class EventsLostException : RuntimeException("the event stream fell too far behind and was cut off")
