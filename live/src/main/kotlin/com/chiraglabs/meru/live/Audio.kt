package com.chiraglabs.meru.live

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt


/**
 * The phone side of a voice call: mic in at 16 kHz, Gemini's voice out at 24 kHz.
 *
 * Both run as a voice call (MODE_IN_COMMUNICATION, VOICE_COMMUNICATION source,
 * USAGE_VOICE_COMMUNICATION output) so Android's echo canceller knows what the
 * speaker is playing and takes it back out of the mic. That is what lets you
 * cut in on speaker without the model hearing itself.
 */
class CallAudio(
    private val context: Context,
    /** 40 ms of 16 kHz mono PCM16, as soon as it's recorded. */
    private val onMic: (ByteArray) -> Unit,
    /** You started talking over Gemini (heard on the phone, before Google says so). */
    private val onBargeIn: () -> Unit = {},
    /** "auto" (headset if one is connected, else loudspeaker), "speaker", or "earpiece" (held to the ear like a call). */
    private val wantRoute: String = "auto",
    /** Lift a quiet voice (phone a foot or two away) before it goes to Gemini. */
    private val boost: Boolean = false,
    /** A phone call began, or another app took the microphone. */
    private val onTaken: () -> Unit = {},
) {
    // While Gemini talks: what's left of its echo in the mic, and how loud you are over it.
    private var echo = 300.0
    private var bargeFrames = 0
    private var windowMax = 0.0
    private var windowStart = 0L
    private val am = context.getSystemService(AudioManager::class.java)
    private var record: AudioRecord? = null
    @Volatile private var track: AudioTrack? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null
    @Volatile private var running = false
    private var micThread: Thread? = null
    private var playThread: Thread? = null

    /** Audio waiting to be played; [flush] empties it the moment you cut in. */
    private val queue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var epoch = 0

    /** Last time the mic heard a voice above the floor (local estimate of your last word). */
    @Volatile var lastVoiceAt = 0L
        private set
    /** Mic level 0..1 for the screen. */
    @Volatile var level = 0f
    /** The same without a top, so a loud voice still has a shape. */
    @Volatile var loudness = 0f
        private set
    private var floor = 200.0
    /** Loudest 40 ms of your voice since the last [takePeak], for tuning. */
    @Volatile private var peak = 0.0
    fun takePeak(): String { val p = "peak ${peak.toInt()} floor ${floor.toInt()}"; peak = 0.0; return p }
    /** Something is still coming out of the speaker. */
    val speaking: Boolean get() = queue.isNotEmpty() || SystemClock.elapsedRealtime() < playingUntil
    @Volatile private var playingUntil = 0L

    var aecOn = false
        private set
    var route = ""
        private set

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        // Asked before Meru sets its own: a phone call that is on or ringing goes first.
        if (Taken.by(am.mode)) return onTaken()
        running = true
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        pickRoute()

        val inRate = 16_000
        val minIn = AudioRecord.getMinBufferSize(inRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, inRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minIn, 640 * 8),
        )
        record = rec
        if (AcousticEchoCanceler.isAvailable()) {
            aec = AcousticEchoCanceler.create(rec.audioSessionId)?.also { it.enabled = true }
        }
        if (NoiseSuppressor.isAvailable()) {
            ns = NoiseSuppressor.create(rec.audioSessionId)?.also { it.enabled = true }
        }
        // Evens out the voice level, so a voice from further away isn't lost in the quiet.
        if (AutomaticGainControl.isAvailable()) {
            agc = AutomaticGainControl.create(rec.audioSessionId)?.also { it.enabled = true }
        }
        aecOn = aec?.enabled == true
        // The microphone before the speaker: you may be talking already, and Meru has nothing to say yet.
        rec.startRecording()
        micThread = Thread({ micLoop(rec) }, "mic").also { it.start() }
        TestLog.d("mic on")
        listenForOthers(rec)

        val outRate = 24_000
        val minOut = AudioTrack.getMinBufferSize(outRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val tr = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(outRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            // Small buffer: every ms here is added to each reply. The queue above absorbs network bursts.
            .setBufferSizeInBytes(maxOf(minOut, 1920))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        track = tr
        tr.play()
        TestLog.d("speaker buffer ${tr.bufferSizeInFrames * 1000 / outRate} ms, minOut ${minOut / 2 * 1000 / outRate} ms")

        playThread = Thread({ playLoop(tr) }, "speaker").also { it.start() }
        TestLog.d("audio started aec=$aecOn ns=${ns?.enabled} agc=${agc?.enabled} boost=$boost route=$route")
    }

    private val modes = AudioManager.OnModeChangedListener { mode -> if (running && Taken.by(mode)) onTaken() }
    private val silenced = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            // Android can silence the microphone for a moment while the call is still starting.
            if (isSilenced()) main.postDelayed({ if (running && isSilenced()) onTaken() }, 1_000)
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private fun isSilenced() = runCatching { record?.activeRecordingConfiguration?.isClientSilenced }.getOrNull() == true

    /** No permission is needed for either: the phone's sound mode, and Android's word that this microphone gets silence. */
    private fun listenForOthers(rec: AudioRecord) {
        runCatching { am.addOnModeChangedListener(main::post, modes) }
        runCatching { rec.registerAudioRecordingCallback(main::post, silenced) }
    }

    /** Auto: headset if one is in, else the loudspeaker. Or the loudspeaker / earpiece, as chosen. */
    private fun pickRoute() {
        val devices = am.availableCommunicationDevices
        val headsets = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        )
        val prefer = when (wantRoute) {
            "speaker" -> listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            "earpiece" -> listOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
            else -> headsets + AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }
        val dev = prefer.firstNotNullOfOrNull { t -> devices.firstOrNull { it.type == t } }
        if (dev != null) am.setCommunicationDevice(dev)
        route = when (dev?.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "loudspeaker"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
            null -> "default"
            else -> dev.productName?.toString()?.ifBlank { null } ?: "headset"
        }
    }

    private fun micLoop(rec: AudioRecord) {
        val frame = ByteArray(1280) // 40 ms
        while (running) {
            var got = 0
            while (got < frame.size && running) {
                val n = rec.read(frame, got, frame.size - got)
                // A microphone that was taken away answers at once, over and over.
                if (n <= 0) { Thread.sleep(20); break }
                got += n
            }
            if (!running || got < frame.size) continue
            // Boost only while Gemini is quiet: boosting its leftover echo would make it hear itself.
            if (boost && !speaking) amplify(frame, 2.5)
            // Loudness of this 40 ms, to estimate when you stopped talking.
            var sum = 0.0
            var i = 0
            while (i < frame.size) {
                val s = ((frame[i + 1].toInt() shl 8) or (frame[i].toInt() and 0xff)).toShort().toInt()
                sum += s.toDouble() * s
                i += 2
            }
            val rms = sqrt(sum / (frame.size / 2))
            loudness = (rms / 4000.0).toFloat()
            level = (rms / 4000.0).coerceIn(0.0, 1.0).toFloat()
            // Room noise floor: falls fast, rises slowly, so speech doesn't drag it up.
            floor = if (rms < floor) floor * 0.8 + rms * 0.2 else floor * 0.995 + rms * 0.005
            val voice = rms > maxOf(250.0, floor * 3)
            // Only count it as you while the speaker is quiet, so leftover echo can't fake a word.
            if (speaking) {
                val now = SystemClock.elapsedRealtime()
                if (windowStart == 0L) windowStart = now
                if (rms > windowMax) windowMax = rms
                if (now - windowStart >= 500) {
                    TestLog.d("while gemini talks: mic max ${windowMax.toInt()} echo ${echo.toInt()}")
                    windowMax = 0.0; windowStart = now
                }
                // Low enough for a voice a foot or two away; still well over the echo and the room.
                val bargeAt = maxOf(600.0, echo * 3, floor * 4)
                if (rms > bargeAt) bargeFrames++ else {
                    bargeFrames = 0
                    echo = echo * 0.95 + rms * 0.05
                }
                // 120 ms of voice clearly above the echo: you're talking. Stop the speaker now.
                if (bargeFrames == 3) {
                    TestLog.d("local barge-in: rms ${rms.toInt()} over echo ${echo.toInt()}")
                    onBargeIn()
                }
            } else {
                windowStart = 0L; windowMax = 0.0; bargeFrames = 0
            }
            if (voice && !speaking) {
                lastVoiceAt = SystemClock.elapsedRealtime()
                if (rms > peak) peak = rms
            }
            onMic(frame.copyOf())
        }
    }

    /** Louder by [gain], rounding off peaks instead of clipping them hard. */
    private fun amplify(frame: ByteArray, gain: Double) {
        var i = 0
        while (i < frame.size) {
            val s = ((frame[i + 1].toInt() shl 8) or (frame[i].toInt() and 0xff)).toShort().toInt()
            val x = s * gain / 32768.0
            val y = (kotlin.math.tanh(x) * 32767.0).toInt()
            frame[i] = (y and 0xff).toByte()
            frame[i + 1] = ((y shr 8) and 0xff).toByte()
            i += 2
        }
    }

    private fun playLoop(tr: AudioTrack) {
        while (running) {
            val chunk = queue.poll(50, TimeUnit.MILLISECONDS) ?: continue
            val myEpoch = epoch
            var off = 0
            while (off < chunk.size && running && myEpoch == epoch) {
                val n = tr.write(chunk, off, minOf(960, chunk.size - off)) // 20 ms slices: a cut-in stops within one
                if (n <= 0) break
                off += n
                replyWritten += n
            }
            // Bytes / (24000 * 2) seconds still sit in the track's buffer after write returns.
            playingUntil = SystemClock.elapsedRealtime() + 120
        }
    }

    /** Bytes of this reply actually written to the speaker, since [newReply]. */
    @Volatile private var replyWritten = 0L
    fun newReply() { replyWritten = 0 }
    /** Roughly how much of this reply has come out of the speaker (written, less what's still in its buffer). */
    fun replyHeardBytes(): Long = maxOf(0L, replyWritten - (track?.bufferSizeInFrames ?: 0) * 2L)

    fun play(pcm24k: ByteArray) {
        queue.offer(pcm24k)
    }

    /** You cut in: drop everything not yet heard, at once. */
    fun flush() {
        epoch++
        queue.clear()
        track?.let {
            it.pause()
            it.flush()
            it.play()
        }
        playingUntil = 0
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { am.removeOnModeChangedListener(modes) }
        runCatching { record?.unregisterAudioRecordingCallback(silenced) }
        micThread?.join(300)
        playThread?.join(300)
        runCatching { record?.stop() }
        record?.release(); record = null
        aec?.release(); aec = null
        ns?.release(); ns = null
        agc?.release(); agc = null
        runCatching { track?.stop() }
        track?.release(); track = null
        queue.clear()
        am.clearCommunicationDevice()
        // A phone call that took over has set its own.
        if (!Taken.by(am.mode)) am.mode = AudioManager.MODE_NORMAL
        TestLog.d("audio stopped")
    }
}

/** Whether the phone is busy with a call of its own. Meru's own mode, and an internet call's, is IN_COMMUNICATION. */
internal object Taken {
    fun by(mode: Int) = mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_CALL_SCREENING ||
        mode == AudioManager.MODE_CALL_REDIRECT || mode == AudioManager.MODE_COMMUNICATION_REDIRECT
}
