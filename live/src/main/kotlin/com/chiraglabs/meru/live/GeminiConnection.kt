package com.chiraglabs.meru.live

import android.os.SystemClock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

internal const val GEMINI_SOCKET_URL =
    "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

internal class GeminiConnection(
    private val key: String,
    private val socketUrl: String,
    private val options: SessionOptions,
    private val emit: (ProviderEvent) -> Unit,
) : VoiceProviderSession {
    override val capabilities = ProviderCapabilities(audio = true, actions = true, search = true)
    private val protocol = GeminiProtocol(options)
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var ws: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var stopped = false
    @Volatile private var handle: String? = null
    @Volatile private var reconnects = 0

    @Volatile private var connectAt = 0L

    override fun start() {
        TestLog.d("starting: model ${options.model}, google search ${if (options.search) "on" else "off"}")
        connect(null)
    }

    private fun connect(resume: String?) {
        ready = false
        connectAt = SystemClock.elapsedRealtime()
        emit(ProviderEvent.Connecting(resume != null))
        val req = Request.Builder().url("$socketUrl?key=$key").build()
        ws = client.newWebSocket(req, Listener(resume))
    }

    /** 40 ms of mic audio. Dropped until Google says setup is complete. */
    override fun sendMic(pcm16k: ByteArray) {
        if (!ready || stopped) return
        ws?.send(protocol.audio(pcm16k))
    }

    /** The mic was let go (hold to talk): Google answers now instead of waiting for silence. */
    override fun endAudio() {
        if (!ready || stopped) return
        ws?.send(protocol.endAudio())
    }


    override fun sendText(text: String) { ws?.send(protocol.text(text, true)) }

    override fun correct(text: String, turnComplete: Boolean) { ws?.send(protocol.text(text, turnComplete)) }

    override fun stop() {
        stopped = true
        ws?.close(1000, "bye")
        ws = null
    }

    private inner class Listener(private val resume: String?) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(protocol.setup(resume))
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(webSocket, text)

        override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) = handle(webSocket, bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (webSocket !== ws) return
            TestLog.d("closed $code $reason")
            ended("Closed ($code) ${reason.ifBlank { "" }}".trim())
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket !== ws) return
            TestLog.d("failure ${response?.code} ${t.message}")
            ended("Connection failed: ${response?.code ?: ""} ${t.message ?: t.javaClass.simpleName}".trim())
        }
    }

    private fun ended(reason: String) {
        ready = false
        if (stopped) return
        val h = handle
        if (h != null && reconnects < 5) {
            reconnects++
            connect(h)
        } else {
            emit(ProviderEvent.Ended(reason))
        }
    }

    private fun handle(socket: WebSocket, text: String) {
        if (socket !== ws || stopped) return
        protocol.receive(text, { event ->
            if (event === ProviderEvent.Ready) {
                ready = true
                reconnects = 0
                TestLog.d("setup complete in ${SystemClock.elapsedRealtime() - connectAt} ms")
            }
            emit(event)
        }, { socket.send(it) }, transfer = {
            TestLog.d("goAway $it")
            val h = handle
            if (h != null && !stopped) {
                connect(h)
                socket.close(1000, "moving")
            }
        }, resume = { handle = it })
    }
}
