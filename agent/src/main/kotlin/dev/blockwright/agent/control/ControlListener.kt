package dev.blockwright.agent.control

import java.net.http.WebSocket
import java.nio.ByteBuffer
import java.util.concurrent.CompletionStage

/**
 * Reassembles text frames and drops a frame that grows beyond [maxBytes] (UTF-8) without ever holding more than the
 * cap. One message is requested at a time, so the transport never reads ahead of the handler.
 */
class ControlListener(
    private val handler: ControlHandler,
    private val maxBytes: Int,
    private val attach: (WebSocket) -> Unit,
) : WebSocket.Listener {
    private val frame = StringBuilder()
    private var bytes = 0
    private var dropping = false

    override fun onOpen(webSocket: WebSocket) {
        attach(webSocket)
        webSocket.request(1)
        handler.onOpen()
    }

    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
        if (!dropping) {
            bytes += data.toString().toByteArray(Charsets.UTF_8).size
            if (bytes > maxBytes) {
                dropping = true
                frame.setLength(0)
                handler.onTooLarge()
            } else {
                frame.append(data)
            }
        }
        if (last) {
            val text = frame.toString()
            val deliver = !dropping
            frame.setLength(0)
            bytes = 0
            dropping = false
            if (deliver) handler.onFrame(text)
        }
        webSocket.request(1)
        return null
    }

    override fun onBinary(webSocket: WebSocket, data: ByteBuffer, last: Boolean): CompletionStage<*>? {
        handler.onBinary()
        webSocket.request(1)
        return null
    }

    override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
        handler.onClosed(statusCode, reason)
        return null
    }

    override fun onError(webSocket: WebSocket, error: Throwable) = handler.onFailure(error)
}
