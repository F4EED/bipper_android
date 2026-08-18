/*
 * Copyright (c) 2026 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
@file:Suppress("MagicNumber", "TooGenericExceptionCaught")

package org.meshtastic.app.pager

import android.content.ContentResolver.SCHEME_ANDROID_RESOURCE
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import androidx.core.net.toUri
import co.touchlab.kermit.Logger
import org.meshtastic.core.resources.R.raw

/**
 * Lecture alarme Gaulix — priorité à la sonnerie FR-Alerte [raw.meshtastic_alert]
 * (MediaPlayer / USAGE_ALARM), qui est fiable sur Crosscall / Samsung. Repli ToneGenerator.
 */
internal object PagerAlertAlarmAudio {

    private const val TONE_VOLUME = 100
    private const val MORSE_UNIT_MS = 90
    private const val MORSE_DIT_MS = MORSE_UNIT_MS
    private const val MORSE_DAH_MS = MORSE_UNIT_MS * 3
    private const val MORSE_ELEMENT_GAP_MS = MORSE_UNIT_MS
    private const val MORSE_LETTER_GAP_MS = MORSE_UNIT_MS * 2
    private const val MORSE_WORD_GAP_MS = MORSE_UNIT_MS * 3
    private const val YELP_HALF_MS = 250
    private const val YELP_CYCLES = 6

    /** URI android.resource://…/meshtastic_alert — même asset que le canal Alert mesh. */
    fun alertSoundUri(context: Context) =
        "$SCHEME_ANDROID_RESOURCE://${context.packageName}/${raw.meshtastic_alert}".toUri()

    /**
     * Boucle la sonnerie FR-Alerte ([raw.meshtastic_alert]). Retourne le player démarré,
     * ou null si échec.
     */
    fun startFrAlerteMediaPlayer(context: Context): MediaPlayer? = try {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(context, alertSoundUri(context))
                isLooping = true
                setVolume(1f, 1f)
                prepare()
                start()
            }
        } catch (e: Exception) {
            Logger.e(e) { "PagerAlertAlarm: MediaPlayer FR-Alerte failed" }
            null
        }

    fun playToneGeneratorFallback(isRunning: () -> Boolean, onCreated: (ToneGenerator) -> Unit) {
        val tg =
            try {
                ToneGenerator(AudioManager.STREAM_ALARM, TONE_VOLUME)
            } catch (e: Exception) {
                Logger.e(e) { "PagerAlertAlarm: ToneGenerator failed" }
                return
            }
        onCreated(tg)
        try {
            while (isRunning()) {
                repeat(2) {
                    if (!isRunning()) break
                    playSos(tg, isRunning)
                    sleepInterruptible(MORSE_WORD_GAP_MS, isRunning)
                }
                repeat(YELP_CYCLES * 2) {
                    if (!isRunning()) break
                    tg.startTone(ToneGenerator.TONE_DTMF_1, YELP_HALF_MS)
                    sleepInterruptible(YELP_HALF_MS, isRunning)
                    tg.startTone(ToneGenerator.TONE_DTMF_9, YELP_HALF_MS)
                    sleepInterruptible(YELP_HALF_MS, isRunning)
                }
            }
        } catch (e: Exception) {
            if (isRunning()) {
                Logger.w(e) { "PagerAlertAlarm: ToneGenerator loop ended" }
            }
        }
    }

    private fun playSos(tg: ToneGenerator, isRunning: () -> Boolean) {
        fun dit() {
            tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, MORSE_DIT_MS)
            sleepInterruptible(MORSE_DIT_MS + MORSE_ELEMENT_GAP_MS, isRunning)
        }
        fun dah() {
            tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, MORSE_DAH_MS)
            sleepInterruptible(MORSE_DAH_MS + MORSE_ELEMENT_GAP_MS, isRunning)
        }
        dit()
        dit()
        dit()
        sleepInterruptible(MORSE_LETTER_GAP_MS, isRunning)
        dah()
        dah()
        dah()
        sleepInterruptible(MORSE_LETTER_GAP_MS, isRunning)
        dit()
        dit()
        dit()
    }

    private fun sleepInterruptible(ms: Int, isRunning: () -> Boolean) {
        if (!isRunning() || ms <= 0) return
        try {
            Thread.sleep(ms.toLong())
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
