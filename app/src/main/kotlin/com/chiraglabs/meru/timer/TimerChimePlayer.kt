package com.chiraglabs.meru.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.os.VibratorManager
import com.chiraglabs.meru.settings.TimerChimeOption

/**
 * Manages timer completion acoustic chimes and preview playback.
 * Configured with USAGE_ALARM so the completion chime sounds clearly
 * even when the device is resting or screen is locked.
 */
object TimerChimePlayer {

    private var previewPlayer: MediaPlayer? = null
    private var previewingOption: TimerChimeOption? = null

    /**
     * Plays the completion chime and optional haptic pulse when a focus
     * timer countdown reaches its target limit.
     */
    fun play(context: Context, option: TimerChimeOption, vibrate: Boolean = true) {
        if (vibrate) {
            triggerVibration(context)
        }

        when {
            option.rawResId != null -> {
                try {
                    val player = MediaPlayer.create(
                        context,
                        option.rawResId,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                        0,
                    )
                    player?.setOnCompletionListener { mp ->
                        try { mp.release() } catch (_: Exception) {}
                    }
                    player?.setOnErrorListener { mp, _, _ ->
                        try { mp.release() } catch (_: Exception) {}
                        true
                    }
                    player?.start()
                } catch (_: Exception) {}
            }
            option == TimerChimeOption.SYSTEM -> {
                try {
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    val ringtone = RingtoneManager.getRingtone(context, uri)
                    ringtone?.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    ringtone?.play()
                } catch (_: Exception) {}
            }
            option == TimerChimeOption.NONE -> {
                // Silent; vibration handled above
            }
        }
    }

    /**
     * Previews a chime sound in Settings. Tapping an active preview stops it.
     * Returns true if preview started, false if stopped.
     */
    fun togglePreview(
        context: Context,
        option: TimerChimeOption,
        onPreviewStopped: () -> Unit = {},
    ): Boolean {
        if (previewingOption == option && previewPlayer?.isPlaying == true) {
            stopPreview()
            onPreviewStopped()
            return false
        }

        stopPreview()

        if (option == TimerChimeOption.NONE) {
            triggerVibration(context)
            onPreviewStopped()
            return false
        }

        if (option.rawResId != null) {
            try {
                val player = MediaPlayer.create(
                    context,
                    option.rawResId,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                    0,
                )
                if (player == null) {
                    onPreviewStopped()
                    return false
                }
                player.setOnCompletionListener { mp ->
                    try { mp.release() } catch (_: Exception) {}
                    if (previewPlayer == mp) {
                        previewPlayer = null
                        previewingOption = null
                        onPreviewStopped()
                    }
                }
                player.setOnErrorListener { mp, _, _ ->
                    try { mp.release() } catch (_: Exception) {}
                    if (previewPlayer == mp) {
                        previewPlayer = null
                        previewingOption = null
                        onPreviewStopped()
                    }
                    true
                }
                previewPlayer = player
                previewingOption = option
                player.start()
                return true
            } catch (_: Exception) {
                onPreviewStopped()
                return false
            }
        } else if (option == TimerChimeOption.SYSTEM) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val ringtone = RingtoneManager.getRingtone(context, uri)
                ringtone?.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                ringtone?.play()
                return false
            } catch (_: Exception) {
                onPreviewStopped()
                return false
            }
        }

        onPreviewStopped()
        return false
    }

    fun stopPreview() {
        try {
            previewPlayer?.stop()
            previewPlayer?.release()
        } catch (_: Exception) {}
        previewPlayer = null
        previewingOption = null
    }

    private fun triggerVibration(context: Context) {
        try {
            val timings = longArrayOf(0, 180, 100, 260)
            val amplitudes = intArrayOf(0, 180, 0, 240)

            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            val effect = VibrationEffect.createWaveform(timings, amplitudes, -1)
            manager?.vibrate(CombinedVibration.createParallel(effect))
        } catch (_: Exception) {}
    }
}
