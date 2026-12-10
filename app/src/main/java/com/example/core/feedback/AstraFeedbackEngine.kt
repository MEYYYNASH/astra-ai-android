package com.example.core.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.data.preferences.AstraPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Provides subtle, tasteful haptic feedback and synthesized glassy UI sound effects
 * for screen-zone capture, zone locking, verified AI answers, and clipboard copy actions.
 *
 * - Respects user toggles ([AstraPreferences.hapticFeedbackEnabled] & [AstraPreferences.soundEffectsEnabled]).
 * - Respects device Silent/Vibrate mode so sounds never play unexpectedly.
 * - Synthesizes lightweight PCM sonification chimes off the main thread without external audio assets
 *   or interrupting background media playback.
 */
class AstraFeedbackEngine(private val context: Context) {

    private val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun playScanCapture(prefs: AstraPreferences) {
        if (prefs.hapticFeedbackEnabled) {
            triggerHaptic(HapticStyle.SCAN_TICK)
        }
        if (prefs.soundEffectsEnabled) {
            playChimeAsync(SoundStyle.CAPTURE_SHUTTER)
        }
    }

    fun playZoneLocked(prefs: AstraPreferences) {
        if (prefs.hapticFeedbackEnabled) {
            triggerHaptic(HapticStyle.ZONE_LOCK)
        }
        if (prefs.soundEffectsEnabled) {
            playChimeAsync(SoundStyle.ZONE_LOCK)
        }
    }

    fun playAnswerReceived(prefs: AstraPreferences, highConfidence: Boolean) {
        if (prefs.hapticFeedbackEnabled) {
            triggerHaptic(if (highConfidence) HapticStyle.ANSWER_SUCCESS else HapticStyle.ANSWER_REVIEW)
        }
        if (prefs.soundEffectsEnabled) {
            playChimeAsync(if (highConfidence) SoundStyle.ANSWER_SUCCESS else SoundStyle.ANSWER_REVIEW)
        }
    }

    fun playAnswerCopied(prefs: AstraPreferences) {
        if (prefs.hapticFeedbackEnabled) {
            triggerHaptic(HapticStyle.ZONE_LOCK)
        }
        if (prefs.soundEffectsEnabled) {
            playChimeAsync(SoundStyle.COPIED)
        }
    }

    fun playError(prefs: AstraPreferences) {
        if (prefs.hapticFeedbackEnabled) {
            triggerHaptic(HapticStyle.ERROR_NUDGE)
        }
        if (prefs.soundEffectsEnabled) {
            playChimeAsync(SoundStyle.ERROR_SOFT)
        }
    }

    private fun triggerHaptic(style: HapticStyle) {
        runCatching {
            val vibrator = obtainVibrator() ?: return
            if (!vibrator.hasVibrator()) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                when (style) {
                    HapticStyle.SCAN_TICK ->
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                    HapticStyle.ZONE_LOCK ->
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                    HapticStyle.ANSWER_SUCCESS ->
                        vibrator.vibrate(
                            VibrationEffect.createWaveform(
                                longArrayOf(0L, 16L, 58L, 26L),
                                intArrayOf(0, 75, 0, 125),
                                -1
                            )
                        )
                    HapticStyle.ANSWER_REVIEW ->
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                    HapticStyle.ERROR_NUDGE ->
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = when (style) {
                    HapticStyle.SCAN_TICK -> VibrationEffect.createOneShot(14L, 70)
                    HapticStyle.ZONE_LOCK -> VibrationEffect.createOneShot(18L, 95)
                    HapticStyle.ANSWER_SUCCESS -> VibrationEffect.createWaveform(
                        longArrayOf(0L, 16L, 55L, 24L),
                        intArrayOf(0, 80, 0, 130),
                        -1
                    )
                    HapticStyle.ANSWER_REVIEW -> VibrationEffect.createOneShot(20L, 85)
                    HapticStyle.ERROR_NUDGE -> VibrationEffect.createWaveform(
                        longArrayOf(0L, 18L, 45L, 18L),
                        intArrayOf(0, 95, 0, 95),
                        -1
                    )
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val ms = when (style) {
                    HapticStyle.SCAN_TICK -> 14L
                    HapticStyle.ZONE_LOCK, HapticStyle.ANSWER_REVIEW -> 18L
                    HapticStyle.ANSWER_SUCCESS, HapticStyle.ERROR_NUDGE -> 28L
                }
                @Suppress("DEPRECATION")
                vibrator.vibrate(ms)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun obtainVibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private fun playChimeAsync(style: SoundStyle) {
        audioScope.launch {
            runCatching {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@launch
                if (audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) return@launch

                val samples = synthesizeSamples(style)
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val byteLength = samples.size * 2
                val bufferSize = maxOf(minBuf, byteLength)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(bufferSize)
                    .build()

                try {
                    track.write(samples, 0, samples.size)
                    track.play()
                    val durationMs = (samples.size * 1000L) / SAMPLE_RATE
                    Thread.sleep(durationMs + 45L)
                } finally {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
        }
    }

    private fun synthesizeSamples(style: SoundStyle): ShortArray {
        val notes = when (style) {
            // Subtle airy crystal shutter tap
            SoundStyle.CAPTURE_SHUTTER -> listOf(
                ToneSpec(freqHz = 987.77, startMs = 0, durationMs = 65, gain = 0.14),
                ToneSpec(freqHz = 1318.51, startMs = 35, durationMs = 75, gain = 0.11)
            )
            // Soft glass lock click
            SoundStyle.ZONE_LOCK -> listOf(
                ToneSpec(freqHz = 783.99, startMs = 0, durationMs = 55, gain = 0.13)
            )
            // Warm harmonious ascending crystal chime (G5 -> B5 -> D6)
            SoundStyle.ANSWER_SUCCESS -> listOf(
                ToneSpec(freqHz = 783.99, startMs = 0, durationMs = 110, gain = 0.14),
                ToneSpec(freqHz = 987.77, startMs = 65, durationMs = 130, gain = 0.14),
                ToneSpec(freqHz = 1174.66, startMs = 125, durationMs = 160, gain = 0.12)
            )
            // Gentle neutral two-note ping for manual confirmation
            SoundStyle.ANSWER_REVIEW -> listOf(
                ToneSpec(freqHz = 659.25, startMs = 0, durationMs = 95, gain = 0.12),
                ToneSpec(freqHz = 880.00, startMs = 70, durationMs = 120, gain = 0.11)
            )
            // Crisp quick copy confirmation
            SoundStyle.COPIED -> listOf(
                ToneSpec(freqHz = 1046.50, startMs = 0, durationMs = 70, gain = 0.13)
            )
            // Subtle soft low tone for errors
            SoundStyle.ERROR_SOFT -> listOf(
                ToneSpec(freqHz = 392.00, startMs = 0, durationMs = 95, gain = 0.12),
                ToneSpec(freqHz = 329.63, startMs = 85, durationMs = 115, gain = 0.11)
            )
        }

        val totalMs = notes.maxOf { it.startMs + it.durationMs }
        val totalSamples = (SAMPLE_RATE * totalMs) / 1000
        val mix = DoubleArray(totalSamples)

        for (note in notes) {
            val startIdx = (SAMPLE_RATE * note.startMs) / 1000
            val count = (SAMPLE_RATE * note.durationMs) / 1000
            val attackSamples = maxOf(1, (SAMPLE_RATE * 8) / 1000)
            for (i in 0 until count) {
                val idx = startIdx + i
                if (idx >= totalSamples) break
                val t = i.toDouble() / SAMPLE_RATE.toDouble()
                val progress = i.toDouble() / count.toDouble()
                val attack = if (i < attackSamples) i.toDouble() / attackSamples.toDouble() else 1.0
                val decay = exp(-4.2 * progress)
                val env = attack * decay
                // Pure fundamental + faint 2nd harmonic for a glassy bell timbre
                val wave = sin(2.0 * PI * note.freqHz * t) + 0.18 * sin(4.0 * PI * note.freqHz * t)
                mix[idx] += wave * note.gain * env
            }
        }

        return ShortArray(totalSamples) { i ->
            (mix[i].coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private data class ToneSpec(
        val freqHz: Double,
        val startMs: Int,
        val durationMs: Int,
        val gain: Double
    )

    private enum class HapticStyle {
        SCAN_TICK, ZONE_LOCK, ANSWER_SUCCESS, ANSWER_REVIEW, ERROR_NUDGE
    }

    private enum class SoundStyle {
        CAPTURE_SHUTTER, ZONE_LOCK, ANSWER_SUCCESS, ANSWER_REVIEW, COPIED, ERROR_SOFT
    }

    companion object {
        private const val SAMPLE_RATE = 24_000
    }
}
