package com.example.util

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

    fun playHubConnected() {
        if (!enabled) return
        playSequence(
            listOf(
                ToneGenerator.TONE_PROP_BEEP to 75,
                ToneGenerator.TONE_PROP_ACK to 90
            ),
            volume = 62
        )
    }

    fun playShareOpened() {
        if (!enabled) return
        playSequence(
            listOf(ToneGenerator.TONE_PROP_BEEP2 to 65),
            volume = 55
        )
    }

    fun playMessageAlert() {
        if (!enabled) return
        playSequence(
            listOf(
                ToneGenerator.TONE_PROP_PROMPT to 80,
                ToneGenerator.TONE_PROP_BEEP to 65
            ),
            volume = 72
        )
    }

    private fun playSequence(steps: List<Pair<Int, Int>>, volume: Int) {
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
