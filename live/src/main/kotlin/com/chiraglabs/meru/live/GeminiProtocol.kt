package com.chiraglabs.meru.live

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Wire format only. The connection consumes resumption instructions locally. */
internal class GeminiProtocol(private val options: SessionOptions) {
    private companion object {
        const val FORGET_AT = 25_000
        const val FORGET_TO = 8_000
    }

    fun setup(resume: String?): String = with(options) {
        val setup = JSONObject()
            .put("model", "models/$model")
            .put(
                "generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig", JSONObject().put(
                            "voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)),
                        ),
                    ),
            )
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText))))
            // Google Search for facts it can't know (next season's races), plus Meru's own actions.
            .put("tools", JSONArray().apply {
                if (search) put(JSONObject().put("googleSearch", JSONObject()))
                put(JSONObject().put("functionDeclarations", toolDecls))
            })
            // Notice you starting to talk sooner, so cutting in works over the speaker.
            .put(
                "realtimeInputConfig", JSONObject().put(
                    "automaticActivityDetection", JSONObject().put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        // Don't take a thinking pause as the end of the turn.
                        .put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW")
                        .put("silenceDurationMs", waitMs),
                ),
            )
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            // Everything remembered is paid for again with each answer: in a long call the oldest turns go.
            .put(
                "contextWindowCompression", JSONObject().put("triggerTokens", FORGET_AT)
                    .put("slidingWindow", JSONObject().put("targetTokens", FORGET_TO)),
            )
            .put("sessionResumption", if (resume != null) JSONObject().put("handle", resume) else JSONObject())
        JSONObject().put("setup", setup).toString()
    }

    /** Tokens split by what they were, e.g. "TEXT 96 AUDIO 0": shows whether a voice reply was written at all. */
    private fun byKind(details: JSONArray?): String = details?.let { d ->
        (0 until d.length()).joinToString(" ") { i -> d.getJSONObject(i).let { "${it.optString("modality")} ${it.optInt("tokenCount")}" } }
    } ?: "?"


    fun audio(pcm16k: ByteArray): String {
        val b64 = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
        return "{\"realtimeInput\":{\"audio\":{\"data\":\"$b64\",\"mimeType\":\"audio/pcm;rate=16000\"}}}"
    }

    fun endAudio(): String = """{"realtimeInput":{"audioStreamEnd":true}}"""

    fun text(text: String, turnComplete: Boolean): String =
        JSONObject().put(
                "clientContent", JSONObject()
                    .put("turns", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))))
                    .put("turnComplete", turnComplete),
            ).toString()

    fun results(replies: List<ActionReply>): String {
        val responses = JSONArray()
        for ((call, result, whenIdle) in replies) {
            responses.put(JSONObject().put("id", call.id).put("name", call.name).put("response", result)
                .put("scheduling", if (whenIdle) "WHEN_IDLE" else "SILENT"))
        }
        return JSONObject().put("toolResponse", JSONObject().put("functionResponses", responses)).toString()
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else List(length()) { optString(it) }

    fun receive(
        text: String, emit: (ProviderEvent) -> Unit, reply: (String) -> Unit,
        transfer: (String) -> Unit, resume: (String) -> Unit,
    ) {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        msg.optJSONObject("usageMetadata")?.let { u ->
            u.optInt("totalTokenCount", -1).takeIf { it >= 0 }?.let {
                val detail = "total $it prompt ${u.optInt("promptTokenCount")} response ${u.optInt("responseTokenCount")} tool ${u.optInt("toolUsePromptTokenCount")}" +
                    " | in ${byKind(u.optJSONArray("promptTokensDetails"))} out ${byKind(u.optJSONArray("responseTokensDetails"))}"
                emit(ProviderEvent.Usage(it, detail))
            }
        }
        if (msg.has("setupComplete")) return emit(ProviderEvent.Ready)
        msg.optJSONObject("goAway")?.let { return transfer(it.optString("timeLeft")) }
        msg.optJSONObject("sessionResumptionUpdate")?.let {
            if (it.optBoolean("resumable")) it.optString("newHandle").takeIf(String::isNotEmpty)?.let(resume)
            return
        }
        msg.optJSONObject("voiceActivity")?.let {
            val type = it.optString("type")
            emit(ProviderEvent.Activity(type.ifEmpty { it.toString() }, type == "ACTIVITY_END"))
        }
        msg.optJSONObject("toolCall")?.let { tc ->
            val calls = tc.optJSONArray("functionCalls") ?: JSONArray()
            val batch = List(calls.length()) { i ->
                val c = calls.optJSONObject(i) ?: return
                ActionCall(c.optString("id"), c.optString("name"), c.optJSONObject("args") ?: JSONObject())
            }
            return emit(ProviderEvent.Actions(batch) { reply(results(it)) })
        }
        msg.optJSONObject("toolCallCancellation")?.let {
            return emit(ProviderEvent.Cancelled(it.optJSONArray("ids").strings()))
        }
        val sc = msg.optJSONObject("serverContent") ?: return
        sc.optJSONObject("groundingMetadata")?.let { g ->
            emit(ProviderEvent.Grounding(g.optJSONArray("webSearchQueries").strings(), g.optJSONArray("groundingChunks")?.length() ?: 0))
        }
        val audio = buildList {
            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts") ?: return@buildList
            for (i in 0 until parts.length()) {
                val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data") ?: continue
                add(Base64.decode(data, Base64.DEFAULT))
            }
        }
        emit(ProviderEvent.Content(
            input = sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf(String::isNotEmpty),
            output = sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf(String::isNotEmpty),
            audio = audio, interrupted = sc.optBoolean("interrupted"), complete = sc.optBoolean("turnComplete"),
            hasOutput = sc.has("outputTranscription") || sc.has("modelTurn"),
        ))
    }
}
