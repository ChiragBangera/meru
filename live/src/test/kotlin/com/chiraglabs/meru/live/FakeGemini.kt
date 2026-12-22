package com.chiraglabs.meru.live

import android.util.Base64
import okhttp3.Response
import okio.ByteString.Companion.encodeUtf8
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject

/** Keeps everything a session reports. */
internal class Recorder : LiveEvents {
    val statuses = mutableListOf<String>()
    val gemini = mutableListOf<String>()
    val idles = mutableListOf<String>()
    val claims = mutableListOf<String>()
    val tools = mutableListOf<String>()
    val results = mutableListOf<JSONObject>()
    val yours = mutableListOf<Pair<String, Boolean>>()
    @Volatile var silentSaves = 0
    @Volatile var nothingDone = 0
    @Volatile var ready = false

    override fun status(text: String) { synchronized(this) { statuses += text } }
    override fun you(text: String, newTurn: Boolean) { synchronized(this) { yours += text to newTurn } }
    override fun gemini(text: String, newTurn: Boolean) { synchronized(this) { gemini += text } }
    override fun geminiCut(heard: String) = Unit
    override fun latency(fromLastWordMs: Long?, fromServerEndMs: Long?) = Unit
    override fun tokens(total: Int) = Unit
    override fun searched(queries: String) = Unit
    override fun tool(name: String, args: JSONObject, result: JSONObject) { synchronized(this) { tools += name; results += result } }
    override fun ended(reason: String) = Unit
    override fun ready() { ready = true }
    override fun idle(reply: String) { synchronized(this) { idles += reply } }
    override fun silentSaved() { silentSaves++ }
    override fun nothingDone() { nothingDone++ }
    override fun claimCaught(reply: String) { synchronized(this) { claims += reply } }
}

/** A local stand-in for Google: sends what the real one sends, in the order a test chooses. */
internal class FakeGemini {
    val server = MockWebServer()
    @Volatile private var ws: WebSocket? = null
    private val incoming = mutableListOf<String>()

    init {
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { ws = webSocket }
            override fun onMessage(webSocket: WebSocket, text: String) {
                synchronized(incoming) { incoming += text }
                if (text.contains("\"setup\"")) webSocket.send("{\"setupComplete\":{}}")
            }
        }))
        server.start()
    }

    val url: String get() = server.url("/").toString().replaceFirst("http", "ws")

    fun send(json: String) = requireNotNull(ws).send(json)
    fun sendBinary(json: String) = requireNotNull(ws).send(json.encodeUtf8())
    fun send(obj: JSONObject) = send(obj.toString())

    fun awaitClient(needle: String, timeoutMs: Long = 4000): String {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            synchronized(incoming) {
                val hit = incoming.firstOrNull { it.contains(needle) }
                if (hit != null) { incoming.remove(hit); return hit }
            }
            Thread.sleep(20)
        }
        throw AssertionError("client never sent $needle; saw ${synchronized(incoming) { incoming.toList() }}")
    }

    fun sent(needle: String) = synchronized(incoming) { incoming.any { it.contains(needle) } }

    fun sendReply(text: String) {
        send(JSONObject().put("serverContent", JSONObject().put("outputTranscription", JSONObject().put("text", text))))
        val pcm = Base64.encodeToString(byteArrayOf(0, 0), Base64.NO_WRAP)
        val part = JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/pcm;rate=24000").put("data", pcm))
        send(JSONObject().put("serverContent", JSONObject().put("modelTurn", JSONObject().put("parts", JSONArray().put(part)))))
        send(JSONObject().put("serverContent", JSONObject().put("turnComplete", true)))
    }

    /** What Google heard you say, as it arrives: in pieces, and sometimes after the action it led to. */
    fun hears(words: String) = send(JSONObject().put("serverContent", JSONObject().put("inputTranscription", JSONObject().put("text", words))))

    /** Google noticed you start or stop talking. */
    fun voice(type: String) = send(JSONObject().put("voiceActivity", JSONObject().put("type", type)))

    fun sendToolCall(name: String, args: JSONObject) = sendToolCalls(name to args)

    /** Several actions asked for together, as Google sends them for one sentence. */
    fun sendToolCalls(vararg calls: Pair<String, JSONObject>) {
        val list = JSONArray(calls.mapIndexed { i, (name, args) -> JSONObject().put("id", "c${i + 1}").put("name", name).put("args", args) })
        send(JSONObject().put("toolCall", JSONObject().put("functionCalls", list)))
        // Gemini closes the model turn that asked for the tool; the answer is a new turn.
        send(JSONObject().put("serverContent", JSONObject().put("turnComplete", true)))
    }

    fun close() { ws?.close(1000, "done"); server.shutdown() }
}
