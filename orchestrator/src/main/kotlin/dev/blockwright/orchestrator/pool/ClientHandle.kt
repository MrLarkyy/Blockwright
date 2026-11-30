package dev.blockwright.orchestrator.pool

import java.util.concurrent.CompletableFuture

/** A reserved pool slot; [stopped] completes once the client is stopped and the slot is free again. */
class ClientHandle(val id: String, val stopped: CompletableFuture<Unit>)
