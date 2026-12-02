package dev.klavia.ime.ime

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dev.klavia.core.model.HapticStrength

class HapticController(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun performKeyFeedback(
        strength: HapticStrength,
        soundEnabled: Boolean,
        strong: Boolean = false,
    ) {
        val vib = vibrator
        if (strength != HapticStrength.OFF && vib?.hasVibrator() == true) {
            val duration = if (strong) (strength.durationMs + 8L) else strength.durationMs
            val amplitude = if (strong) minOf(255, strength.amplitude + 45) else strength.amplitude
            runCatching {
                val effect = if (vib.hasAmplitudeControl()) {
                    VibrationEffect.createOneShot(duration, amplitude.coerceIn(1, 255))
                } else {
                    VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vib.vibrate(effect)
            }
        }
        if (soundEnabled) {
            runCatching {
                audioManager?.playSoundEffect(AudioManager.FX_KEY_CLICK, -1f)
            }
        }
    }
}
