package com.devrana.gpsscanner.camera

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.devrana.gpsscanner.domain.FeedbackKind

/**
 * Provides instant, non-blocking audio beeps and haptic vibrations for scan events.
 */
class FeedbackController(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vm?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val toneGenerator: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
    } catch (_: Exception) {
        null
    }

    fun trigger(kind: FeedbackKind, soundEnabled: Boolean) {
        when (kind) {
            FeedbackKind.COMMITTED -> {
                vibrate(110L)
                if (soundEnabled) {
                    try {
                        toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 120)
                    } catch (_: Exception) {
                    }
                }
            }
            FeedbackKind.BUFFERED -> {
                vibrate(45L)
                if (soundEnabled) {
                    try {
                        toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
                    } catch (_: Exception) {
                    }
                }
            }
            FeedbackKind.DUPLICATE,
            FeedbackKind.IGNORED,
            FeedbackKind.NONE -> Unit
        }
    }

    private fun vibrate(durationMs: Long) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(durationMs)
            }
        } catch (_: Exception) {
        }
    }

    fun release() {
        try {
            toneGenerator?.release()
        } catch (_: Exception) {
        }
    }
}
