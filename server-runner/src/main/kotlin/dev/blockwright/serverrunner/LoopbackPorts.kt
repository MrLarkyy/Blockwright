package dev.blockwright.serverrunner

import java.net.InetAddress
import java.net.ServerSocket

internal object LoopbackPorts {
    // A port is free when picked and could be taken before the server binds it; start then fails with the log tail (a
    // Paper server exits early, a Velocity proxy logs that it cannot bind). Callers that need certainty pin the port in
    // their run config.
    fun free(taken: Set<Int> = emptySet()): Int =
        generateSequence { ServerSocket(0, 0, InetAddress.getByName("127.0.0.1")).use { it.localPort } }.first { it !in taken }
}
