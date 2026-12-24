package com.chiraglabs.meru.live

/** One transport per call. The factory owns any credentials. Replies go back via
 * the originating Actions event, never via the current (possibly replaced) socket. */
internal fun interface VoiceProviderFactory {
    fun create(options: SessionOptions, emit: (ProviderEvent) -> Unit): VoiceProviderSession
}

internal interface VoiceProviderSession {
    val capabilities: ProviderCapabilities
    fun start()
    fun sendMic(pcm16k: ByteArray)
    fun endAudio()
    fun sendText(text: String)
    fun correct(text: String, turnComplete: Boolean)
    /** Closes the connection on purpose. Nothing reconnects until [resume], which goes on with the same conversation if it still can. */
    fun pause()
    fun resume()
    fun stop()
}

internal data class ProviderCapabilities(val audio: Boolean, val actions: Boolean, val search: Boolean) {
    fun missing(options: SessionOptions): String? = when {
        !audio -> "audio"
        !actions && options.toolDecls.length() > 0 -> "actions"
        !search && options.search -> "search"
        else -> null
    }
}
