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

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import co.touchlab.kermit.Logger
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sin

/**
 * Synthèse / lecture alarme Gaulix : Morse SOS + sirène US/SAMU.
 * [MediaPlayer] + WAV (fiable Crosscall) ; repli [ToneGenerator].
 */
internal object PagerAlertAlarmAudio {

    private const val ALARM_WAV_NAME = "gaulix_alarm_sos_siren_v2.wav"
    private const val MIN_ALARM_WAV_BYTES = 8_000
    private const val SAMPLE_RATE = 44_100
    private const val AMPLITUDE = 0.95
    private const val FREQ_PIERCING_HZ = 3000.0
    private const val FREQ_WAIL_LOW_HZ = 700.0
    private const val FREQ_WAIL_HIGH_HZ = 1600.0
    private const val MORSE_UNIT_MS = 90
    private const val MORSE_DIT_MS = MORSE_UNIT_MS
    private const val MORSE_DAH_MS = MORSE_UNIT_MS * 3
    private const val MORSE_ELEMENT_GAP_MS = MORSE_UNIT_MS
    private const val MORSE_LETTER_GAP_MS = MORSE_UNIT_MS * 2
    private const val MORSE_WORD_GAP_MS = MORSE_UNIT_MS * 3
    private const val WAIL_HALF_MS = 1600
    private const val WAIL_CYCLES = 2
    private const val YELP_HALF_MS = 250
    private const val YELP_CYCLES = 6
    private const val TONE_VOLUME = 100
    private const val WAV_BITS_PER_SAMPLE = 16
    private const val WAV_CHANNELS = 1
    private const val WAV_HEADER_SIZE = 44
    private const val WAV_FMT_CHUNK_SIZE = 16
    private const val WAV_PCM_FORMAT = 1

    fun startMediaPlayer(context: Context): MediaPlayer? =
        try {
            val wav = ensureAlarmWav(context)
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setDataSource(wav.absolutePath)
                isLooping = true
                setVolume(1f, 1f)
                prepare()
                start()
            }
        } catch (e: Exception) {
            Logger.e(e) { "PagerAlertAlarm: MediaPlayer start failed" }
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

    private fun ensureAlarmWav(context: Context): File {
        val file = File(context.cacheDir, ALARM_WAV_NAME)
        if (file.exists() && file.length() > MIN_ALARM_WAV_BYTES) return file
        val pcm = buildAlarmCyclePcm()
        FileOutputStream(file).use { out ->
            writeWavHeader(out, pcm.size)
            val bytes = ByteArray(pcm.size * 2)
            var bi = 0
            for (sample in pcm) {
                val v = sample.toInt()
                bytes[bi++] = (v and 0xff).toByte()
                bytes[bi++] = (v shr 8 and 0xff).toByte()
            }
            out.write(bytes)
        }
        return file
    }

    private fun writeWavHeader(out: FileOutputStream, numSamples: Int) {
        val byteRate = SAMPLE_RATE * WAV_CHANNELS * WAV_BITS_PER_SAMPLE / 8
        val blockAlign = WAV_CHANNELS * WAV_BITS_PER_SAMPLE / 8
        val dataSize = numSamples * blockAlign
        val chunkSize = WAV_HEADER_SIZE - 8 + dataSize
        val header = ByteArray(WAV_HEADER_SIZE)
        fun writeString(offset: Int, value: String) {
            for (i in value.indices) header[offset + i] = value[i].code.toByte()
        }
        fun writeInt(offset: Int, value: Int) {
            header[offset] = (value and 0xff).toByte()
            header[offset + 1] = (value shr 8 and 0xff).toByte()
            header[offset + 2] = (value shr 16 and 0xff).toByte()
            header[offset + 3] = (value shr 24 and 0xff).toByte()
        }
        fun writeShort(offset: Int, value: Int) {
            header[offset] = (value and 0xff).toByte()
            header[offset + 1] = (value shr 8 and 0xff).toByte()
        }
        writeString(0, "RIFF")
        writeInt(4, chunkSize)
        writeString(8, "WAVE")
        writeString(12, "fmt ")
        writeInt(16, WAV_FMT_CHUNK_SIZE)
        writeShort(20, WAV_PCM_FORMAT)
        writeShort(22, WAV_CHANNELS)
        writeInt(24, SAMPLE_RATE)
        writeInt(28, byteRate)
        writeShort(32, blockAlign)
        writeShort(34, WAV_BITS_PER_SAMPLE)
        writeString(36, "data")
        writeInt(40, dataSize)
        out.write(header)
    }

    private fun buildAlarmCyclePcm(): ShortArray {
        val out = ArrayList<Short>(SAMPLE_RATE * 20)
        fun silence(ms: Int) {
            repeat(samplesFor(ms)) { out.add(0) }
        }
        fun tone(freqHz: Double, ms: Int) {
            val n = samplesFor(ms)
            val amp = (Short.MAX_VALUE * AMPLITUDE).toInt()
            for (i in 0 until n) {
                val t = i.toDouble() / SAMPLE_RATE
                val wave = if (sin(2.0 * Math.PI * freqHz * t) >= 0) 1.0 else -1.0
                out.add((amp * wave).toInt().toShort())
            }
        }
        fun sweep(freqStart: Double, freqEnd: Double, ms: Int) {
            val n = samplesFor(ms)
            val amp = (Short.MAX_VALUE * AMPLITUDE).toInt()
            var phase = 0.0
            for (i in 0 until n) {
                val t = i.toDouble() / n
                val freq = freqStart + (freqEnd - freqStart) * t
                phase += 2.0 * Math.PI * freq / SAMPLE_RATE
                while (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI
                val wave = if (sin(phase) >= 0) 1.0 else -1.0
                out.add((amp * wave).toInt().toShort())
            }
        }
        fun sos() {
            fun dit() {
                tone(FREQ_PIERCING_HZ, MORSE_DIT_MS)
                silence(MORSE_ELEMENT_GAP_MS)
            }
            fun dah() {
                tone(FREQ_PIERCING_HZ, MORSE_DAH_MS)
                silence(MORSE_ELEMENT_GAP_MS)
            }
            dit()
            dit()
            dit()
            silence(MORSE_LETTER_GAP_MS)
            dah()
            dah()
            dah()
            silence(MORSE_LETTER_GAP_MS)
            dit()
            dit()
            dit()
        }
        sos()
        silence(MORSE_WORD_GAP_MS)
        sos()
        silence(MORSE_WORD_GAP_MS)
        repeat(WAIL_CYCLES) {
            sweep(FREQ_WAIL_LOW_HZ, FREQ_WAIL_HIGH_HZ, WAIL_HALF_MS)
            sweep(FREQ_WAIL_HIGH_HZ, FREQ_WAIL_LOW_HZ, WAIL_HALF_MS)
        }
        repeat(YELP_CYCLES) {
            sweep(FREQ_WAIL_LOW_HZ, FREQ_WAIL_HIGH_HZ, YELP_HALF_MS)
            sweep(FREQ_WAIL_HIGH_HZ, FREQ_WAIL_LOW_HZ, YELP_HALF_MS)
        }
        return out.toShortArray()
    }

    private fun samplesFor(ms: Int): Int = SAMPLE_RATE * ms / 1000
}
