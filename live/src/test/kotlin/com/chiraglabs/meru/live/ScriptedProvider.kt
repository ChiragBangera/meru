package com.chiraglabs.meru.live

/** Test transport. No network, authentication, or provider-specific frames. */
internal class ScriptedProvider(
    override val capabilities: ProviderCapabilities = ProviderCapabilities(true, true, true),
) : VoiceProviderFactory, VoiceProviderSession {
    lateinit var emit: (ProviderEvent) -> Unit
    lateinit var options: SessionOptions
    var started = false
    val text = mutableListOf<String>()
    val corrections = mutableListOf<String>()

    override fun create(options: SessionOptions, emit: (ProviderEvent) -> Unit): VoiceProviderSession {
        this.options = options
        this.emit = emit
        return this
    }

    override fun start() {
        started = true
        emit(ProviderEvent.Connecting(false))
        emit(ProviderEvent.Ready)
    }

    override fun sendText(text: String) { this.text += text }
    override fun correct(text: String, turnComplete: Boolean) { corrections += text }
    override fun sendMic(pcm16k: ByteArray) = Unit
    override fun endAudio() = Unit
    override fun pause() { started = false }
    override fun resume() { started = true; emit(ProviderEvent.Connecting(true)); emit(ProviderEvent.Ready) }
    override fun stop() { started = false }
}
