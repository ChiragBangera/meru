package com.chiraglabs.meru.live

import android.os.SystemClock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal const val GEMINI_SOCKET_URL =
    "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

/** The line to Google: opened once, brought back when it breaks, and closed on purpose during a pause. */
internal class GeminiConnection(
    private val key: String,
    private val socketUrl: String,
    private val options: SessionOptions,
    /** The instructions as they are now, for a conversation that has to start anew. Never called on the main thread. */
    private val renew: () -> String = { options.systemText },
    /** How long to wait before each try, in ms; the last one repeats. */
    private val waits: List<Long> = listOf(0, 500, 1_000, 2_000, 4_000, 8_000),
    private val giveUp: Long = 30_000,
    /** A connection can open and then say nothing. */
    private val answerWithin: Long = 8_000,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val emit: (ProviderEvent) -> Unit,
) : VoiceProviderSession {
    override val capabilities = ProviderCapabilities(audio = true, actions = true, search = true)
    private val protocol = GeminiProtocol(options)
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        // How soon a network that is gone is noticed: what is said until then is lost.
        .pingInterval(5, TimeUnit.SECONDS)
        .build()
    private val later = Executors.newSingleThreadScheduledExecutor { Thread(it, "reconnect").apply { isDaemon = true } }

    /** Guards everything below. Nothing is emitted while it is held. */
    private val lock = Any()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var stopped = false
    private var paused = false
    private var pausedAt = 0L
    private var handle: String? = null
    /** It has worked before: a break is worth trying again. */
    private var worked = false
    /** Grows with every connection, pause and stop, so whatever belongs to an older one does nothing. */
    private var attempt = 0
    /** When it broke, and the tries since. Null: it isn't broken. */
    private var lostAt: Long? = null
    private var tries = 0
    private var connectAt = 0L

    override fun start() {
        TestLog.d("starting: model ${options.model}, google search ${if (options.search) "on" else "off"}")
        emit(ProviderEvent.Connecting(false))
        synchronized(lock) { if (!stopped) connect(protocol, null) }
    }

    /** Holds [lock]. */
    private fun connect(with: GeminiProtocol, resume: String?) {
        ready = false
        connectAt = clock()
        val mine = ++attempt
        val req = Request.Builder().url("$socketUrl?key=$key").build()
        ws = client.newWebSocket(req, Listener(with, resume))
        if (worked) runCatching { later.schedule({ if (synchronized(lock) { mine == attempt && !ready }) lost(null, "no answer") }, answerWithin, TimeUnit.MILLISECONDS) }
    }

    /** With the handle Google gave, or a new conversation that knows how things stand. Never on the main thread. */
    private fun again(mine: Int) {
        val resume = synchronized(lock) { if (mine != attempt) return; handle }
        val with = if (resume != null) protocol else GeminiProtocol(options.copy(systemText = runCatching(renew).getOrDefault(options.systemText)))
        synchronized(lock) { if (mine == attempt && !stopped && !paused) connect(with, resume) }
    }

    /** 40 ms of mic audio. Dropped until Google says setup is complete. */
    override fun sendMic(pcm16k: ByteArray) { send(protocol.audio(pcm16k)) }

    /** The mic was let go (hold to talk): Google answers now instead of waiting for silence. */
    override fun endAudio() { send(protocol.endAudio()) }

    override fun sendText(text: String) { send(protocol.text(text, true)) }

    override fun correct(text: String, turnComplete: Boolean) { send(protocol.text(text, turnComplete)) }

    private fun send(frame: String) {
        if (ready && !stopped) ws?.send(frame)
    }

    override fun pause() = shut("pause") { paused = true; pausedAt = clock() }

    override fun resume() {
        val mine = synchronized(lock) {
            if (stopped || !paused) return
            paused = false
            if (clock() - pausedAt >= HANDLE) handle = null
            // From the tap: a line that doesn't come back is tried again for as long as after a break.
            lostAt = clock()
            tries = 0
            ++attempt
        }
        emit(ProviderEvent.Connecting(true))
        runCatching { later.execute { again(mine) } }
    }

    override fun stop() {
        shut("bye") { stopped = true }
        later.shutdownNow()
    }

    private fun shut(why: String, then: () -> Unit) = synchronized(lock) {
        attempt++
        then()
        ready = false
        lostAt = null
        ws?.close(1000, why)
        ws = null
    }

    private inner class Listener(private val with: GeminiProtocol, private val resume: String?) : WebSocketListener() {
        private var opened = false

        override fun onOpen(webSocket: WebSocket, response: Response) {
            opened = true
            webSocket.send(with.setup(resume))
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(webSocket, text)

        override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) = handle(webSocket, bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            TestLog.d("closed $code $reason")
            refused(webSocket)
            lost(webSocket, "Closed ($code) ${reason.ifBlank { "" }}".trim())
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            TestLog.d("failure ${response?.code} ${t.message}")
            lost(webSocket, "Connection failed: ${response?.code ?: ""} ${t.message ?: t.javaClass.simpleName}".trim())
        }

        /** Google opened the line and closed it again before it was set up: that handle is no good any more. */
        private fun refused(from: WebSocket) = synchronized(lock) { if (from === ws && resume != null && opened && !ready) handle = null }
    }

    /** [from]: the line that broke; null: the one there is now. */
    private fun lost(from: WebSocket?, reason: String) {
        val now = clock()
        val mine: Int
        val wait: Long
        val over: Boolean
        synchronized(lock) {
            if (stopped || paused || from != null && from !== ws) return
            ready = false
            ws?.cancel()
            ws = null
            mine = ++attempt
            val since = lostAt ?: now.also { lostAt = it; tries = 0 }
            wait = waits[tries.coerceAtMost(waits.lastIndex)]
            tries++
            over = !worked || final(reason) || now + wait - since >= giveUp
        }
        emit(if (over) ProviderEvent.Ended(if (final(reason) || !worked) reason else "Connection lost") else ProviderEvent.Connecting(true))
        if (!over) runCatching { later.schedule({ again(mine) }, wait, TimeUnit.MILLISECONDS) }
    }

    /** Trying again won't change these. */
    private fun final(reason: String) = "API key" in reason || "quota" in reason || "model" in reason

    private fun handle(socket: WebSocket, text: String) {
        if (socket !== ws || stopped) return
        protocol.receive(text, { event ->
            if (event === ProviderEvent.Ready) {
                synchronized(lock) {
                    if (socket !== ws) return@receive
                    ready = true
                    worked = true
                    lostAt = null
                }
                TestLog.d("setup complete in ${clock() - connectAt} ms")
            }
            emit(event)
        }, { socket.send(it) }, transfer = {
            TestLog.d("goAway $it")
            // Without a handle there is nothing to move with yet: it closes by itself, and a new one starts.
            if (synchronized(lock) { handle != null && !stopped && !paused && socket === ws }) {
                emit(ProviderEvent.Connecting(true))
                synchronized(lock) { if (!stopped && !paused && socket === ws) connect(protocol, handle) }
                socket.close(1000, "moving")
            }
        }, resume = { h -> synchronized(lock) { if (socket === ws) handle = h } })
    }

    private companion object {
        /** How long Google keeps a conversation that was left: a little less than its two hours. */
        const val HANDLE = 115 * 60_000L
    }
}
