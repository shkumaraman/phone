package com.ska.phone.core.webrtc.network

import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SignalingSocketClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    moshi: Moshi
) {
    private val adapter = moshi.adapter(SignalingEnvelope::class.java)

    private val _connectionStatus = MutableStateFlow(SignalingConnectionStatus.DISCONNECTED)
    val connectionStatus: StateFlow<SignalingConnectionStatus> = _connectionStatus.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _events = MutableSharedFlow<SignalingEnvelope>(extraBufferCapacity = 64)
    val events: SharedFlow<SignalingEnvelope> = _events.asSharedFlow()

    private var socket: WebSocket? = null
    private var currentVirtualNumber: String = ""

    fun connect(wsBaseUrl: String, virtualNumber: String) {
        disconnect()
        if (wsBaseUrl.isBlank() || virtualNumber.isBlank()) {
            _connectionStatus.value = SignalingConnectionStatus.DISCONNECTED
            return
        }
        currentVirtualNumber = virtualNumber
        val fullUrl = buildString {
            append(wsBaseUrl.trim().trimEnd('/'))
            append('/')
            append(virtualNumber.trim())
        }
        val request = try {
            Request.Builder().url(fullUrl).build()
        } catch (e: Exception) {
            _lastError.value = e.message ?: "Invalid WebSocket URL"
            _connectionStatus.value = SignalingConnectionStatus.ERROR
            return
        }
        _lastError.value = null
        _connectionStatus.value = SignalingConnectionStatus.CONNECTING

        socket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    _connectionStatus.value = SignalingConnectionStatus.CONNECTED
                    _lastError.value = null
                    send(
                        SignalingEnvelope(
                            type = "register",
                            from = currentVirtualNumber
                        )
                    )
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val parsed = try {
                        adapter.fromJson(text)
                    } catch (_: Exception) {
                        null
                    }
                    if (parsed != null) {
                        _events.tryEmit(parsed)
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (socket === webSocket) {
                        socket = null
                        _connectionStatus.value = SignalingConnectionStatus.DISCONNECTED
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (socket === webSocket) {
                        socket = null
                        _lastError.value = t.message ?: "Signaling server unreachable"
                        _connectionStatus.value = SignalingConnectionStatus.ERROR
                    }
                }
            }
        )
    }

    fun send(envelope: SignalingEnvelope): Boolean {
        val active = socket ?: return false
        val json = try {
            adapter.toJson(envelope)
        } catch (_: Exception) {
            return false
        }
        return active.send(json)
    }

    fun disconnect() {
        val existing = socket
        socket = null
        existing?.close(1000, "Client closing")
        _connectionStatus.value = SignalingConnectionStatus.DISCONNECTED
    }
}
