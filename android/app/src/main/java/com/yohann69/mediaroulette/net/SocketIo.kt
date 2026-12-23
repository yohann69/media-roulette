package com.yohann69.mediaroulette.net

import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * A small Socket.IO v5 client (websocket transport, text events, default namespace):
 * what the game server speaks, on top of OkHttp. Reconnects by itself.
 *
 * Everything here runs on [scope]'s (main) thread, so events are handled in order.
 */
class SocketIo(
    serverUrl: String,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val onConnect: () -> Unit,
    /** `ack` is set when the server expects an answer. */
    private val onEvent: (name: String, data: JsonElement, ack: (() -> Unit)?) -> Unit,
) {
    private val url = serverUrl.replaceFirst("http", "ws") + "/socket.io/?EIO=4&transport=websocket"
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected
    private val _failures = MutableStateFlow(0)
    /** Connection attempts that failed in a row. */
    val failures: StateFlow<Int> = _failures

    private var ws: WebSocket? = null
    private var wanted = false
    private var retry: Job? = null
    private var watchdog: Job? = null
    private var lastHeard = 0L
    private var nextAck = 0
    private val acks = HashMap<Int, CompletableDeferred<Unit>>()

    fun connect() {
        wanted = true
        if (ws != null) return
        retry?.cancel()
        open()
    }

    fun disconnect() {
        wanted = false
        retry?.cancel()
        drop()
    }

    /** Drops a connection that looks dead and opens a new one right away. */
    fun reconnect() {
        drop()
        connect()
    }

    /** Sends an event. Lost while offline: the server replays what matters when we resume. */
    fun emit(event: String, data: JsonElement? = null): Boolean {
        if (!_connected.value) return false
        return ws?.send("42" + JsonArray(listOfNotNull(JsonPrimitive(event), data))) ?: false
    }

    /** Whether the server still answers. */
    suspend fun ping(timeoutMs: Long): Boolean {
        if (!_connected.value) return false
        val id = nextAck++
        val answer = CompletableDeferred<Unit>()
        acks[id] = answer
        ws?.send("42$id[\"client-ping\"]")
        return (withTimeoutOrNull(timeoutMs) { answer.await() } != null).also { acks.remove(id) }
    }

    private fun open() {
        val socket = http.newWebSocket(Request.Builder().url(url).build(), Listener())
        ws = socket
        // A connection that never completes counts as a failure too.
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (ws === socket && !_connected.value) lost(socket)
        }
    }

    private fun drop() {
        watchdog?.cancel()
        ws?.cancel()
        ws = null
        _connected.value = false
    }

    private fun lost(socket: WebSocket) {
        if (ws !== socket) return
        val wasConnected = _connected.value
        drop()
        if (!wasConnected) _failures.value++
        if (!wanted) return
        retry?.cancel()
        retry = scope.launch {
            delay((RETRY_MS * (_failures.value + 1)).coerceAtMost(MAX_RETRY_MS))
            if (wanted && ws == null) open()
        }
    }

    private fun receive(socket: WebSocket, text: String) {
        if (ws !== socket || text.isEmpty()) return
        lastHeard = SystemClock.elapsedRealtime()
        when (text[0]) {
            '0' -> {
                val open = Json.parseToJsonElement(text.substring(1)).jsonObject
                val silence = open.getValue("pingInterval").jsonPrimitive.long + open.getValue("pingTimeout").jsonPrimitive.long
                socket.send("40")
                watchdog?.cancel()
                // The server pings regularly: silence means the connection is dead.
                watchdog = scope.launch {
                    while (true) {
                        delay(2000)
                        if (SystemClock.elapsedRealtime() - lastHeard > silence) return@launch lost(socket)
                    }
                }
            }
            '1' -> lost(socket)
            '2' -> socket.send("3")
            '4' -> packet(socket, text)
        }
    }

    private fun packet(socket: WebSocket, text: String) {
        when (text.getOrNull(1)) {
            '0' -> {
                _connected.value = true
                _failures.value = 0
                onConnect()
            }
            '1', '4' -> lost(socket)
            '2' -> {
                val start = text.indexOf('[')
                if (start < 0) return
                val id = text.substring(2, start)
                val args = Json.parseToJsonElement(text.substring(start)) as JsonArray
                onEvent(
                    args[0].jsonPrimitive.content,
                    args.getOrNull(1) ?: JsonNull,
                    if (id.isEmpty()) null else { -> socket.send("43$id[]") },
                )
            }
            '3' -> text.substring(2, text.indexOf('[')).toIntOrNull()?.let { acks.remove(it)?.complete(Unit) }
        }
    }

    private inner class Listener : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) { scope.launch { receive(webSocket, text) } }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { scope.launch { lost(webSocket) } }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { scope.launch { lost(webSocket) } }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val RETRY_MS = 1000L
        const val MAX_RETRY_MS = 5000L
    }
}
