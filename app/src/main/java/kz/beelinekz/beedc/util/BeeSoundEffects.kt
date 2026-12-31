package kz.beelinekz.beedc.util

import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lightweight synthesized audio cues for BeeDC events (no bundled audio assets required).
 */
object BeeSoundEffects {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var enabled: Boolean = true

    /** "Do not disturb" silences every sound. */
    @Volatile
    var muted: Boolean = false

    @Volatile
    var volumePercent: Int = 65

    fun playHubConnected() {
        if (!enabled) return
        playSequence(
            listOf(
                ToneGenerator.TONE_PROP_BEEP to 75,
                ToneGenerator.TONE_PROP_ACK to 90
            ),
            relativeFactor = 0.95f
        )
    }

    fun playShareOpened() {
        if (!enabled) return
        playSequence(
            listOf(ToneGenerator.TONE_PROP_BEEP2 to 65),
            relativeFactor = 0.85f
        )
    }

    fun playMessageAlert() {
        if (!enabled) return
        playSequence(
            listOf(
                ToneGenerator.TONE_PROP_PROMPT to 80,
                ToneGenerator.TONE_PROP_BEEP to 65
            ),
            relativeFactor = 1.0f
        )
    }

    private fun playSequence(steps: List<Pair<Int, Int>>, relativeFactor: Float) {
        if (muted) return
        val volume = (volumePercent.coerceIn(15, 100) * relativeFactor).toInt().coerceIn(10, 100)
        scope.launch {
            var toneGen: ToneGenerator? = null
            try {
                toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume)
                steps.forEachIndexed { idx, (tone, durationMs) ->
                    toneGen.startTone(tone, durationMs)
                    if (idx < steps.lastIndex) {
                        delay(durationMs.toLong() + 35L)
                    } else {
                        delay(durationMs.toLong() + 20L)
                    }
                }
            } catch (e: Exception) {
                AppDebugLog.warn("Sound", "Не удалось воспроизвести звук: ${e.message}")
            } finally {
                runCatching { toneGen?.release() }
            }
        }
    }
}
