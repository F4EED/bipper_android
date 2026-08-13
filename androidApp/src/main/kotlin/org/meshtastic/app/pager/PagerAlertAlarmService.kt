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
package org.meshtastic.app.pager

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import co.touchlab.kermit.Logger
import org.meshtastic.core.repository.IncomingPagerAlertEvent
import org.meshtastic.core.resources.R.drawable
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_incoming_alarm_channel
import org.meshtastic.core.resources.bipper_incoming_notification
import org.meshtastic.core.resources.bipper_incoming_title
import org.meshtastic.core.resources.getString
import kotlin.concurrent.thread
import kotlin.math.sin

/**
 * Foreground alarm: piercing Morse **SOS SOS** + sirène américaine type SAMU
 * (wail / yelp, AudioTrack square / USAGE_ALARM, volume max, haut-parleur) +
 * vibration forte — destiné à réveiller même un sommeil profond. Jusqu’à
 * [ACTION_STOP] (ACK UI plein écran).
 */
class PagerAlertAlarmService : Service() {

    private var audioTrack: AudioTrack? = null
    private var alarmThread: Thread? = null
    @Volatile private var alarmRunning = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var previousAlarmVolume: Int? = null
    private var previousRingVolume: Int? = null
    private var previousMusicVolume: Int? = null
    private var previousSpeakerphone: Boolean? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var activeEvent: IncomingPagerAlertEvent? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAlarmAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val event = parseEvent(intent) ?: activeEvent
                if (event == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                activeEvent = event
                ensureChannel()
                val notification = buildNotification(event)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    startForeground(NOTIFICATION_ID, notification)
                }
                startAlarmSound()
                startVibration()
                acquireWakeLock()
                launchFullScreen(event)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopAlarmInternal()
        super.onDestroy()
    }

    private fun stopAlarmAndSelf() {
        stopAlarmInternal()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopAlarmInternal() {
        stopAlarmSound()
        stopVibration()
        abandonAudioFocus()
        restoreVolumesAndSpeaker()
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
        activeEvent = null
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun startAlarmSound() {
        if (alarmRunning) return
        boostVolumesAndSpeaker()
        requestAlarmAudioFocus()
        alarmRunning = true
        alarmThread =
            thread(name = "PagerAlertMorse", isDaemon = true) {
                val track =
                    try {
                        buildAlarmTrack().also {
                            audioTrack = it
                            it.play()
                        }
                    } catch (e: Exception) {
                        Logger.e(e) { "PagerAlertAlarm: AudioTrack failed" }
                        alarmRunning = false
                        return@thread
                    }
                try {
                    // Cycle: SOS SOS (perçant) → sirène US wail/yelp (SAMU) → repeat.
                    while (alarmRunning) {
                        writeSos(track, FREQ_PIERCING_HZ)
                        writeSilence(track, MORSE_WORD_GAP_MS)
                        writeSos(track, FREQ_PIERCING_HZ)
                        writeAmericanSiren(track)
                    }
                } catch (e: Exception) {
                    if (alarmRunning) {
                        Logger.w(e) { "PagerAlertAlarm: playback loop ended" }
                    }
                } finally {
                    try {
                        track.pause()
                        track.flush()
                        track.release()
                    } catch (_: Exception) {
                        // already released
                    }
                    if (audioTrack === track) audioTrack = null
                }
            }
    }

    private fun stopAlarmSound() {
        alarmRunning = false
        alarmThread?.interrupt()
        alarmThread = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Exception) {
            // already stopped
        }
        audioTrack = null
    }

    private fun boostVolumesAndSpeaker() {
        val am = getSystemService(AudioManager::class.java) ?: return
        try {
            previousAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            previousRingVolume = am.getStreamVolume(AudioManager.STREAM_RING)
            previousMusicVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            previousSpeakerphone = am.isSpeakerphoneOn
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            am.setStreamVolume(AudioManager.STREAM_RING, am.getStreamMaxVolume(AudioManager.STREAM_RING), 0)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
        } catch (e: Exception) {
            Logger.w(e) { "PagerAlertAlarm: could not boost volumes / speaker" }
        }
    }

    private fun restoreVolumesAndSpeaker() {
        val am = getSystemService(AudioManager::class.java) ?: return
        try {
            previousAlarmVolume?.let { am.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) }
            previousRingVolume?.let { am.setStreamVolume(AudioManager.STREAM_RING, it, 0) }
            previousMusicVolume?.let { am.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
            previousSpeakerphone?.let { prev ->
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = prev
            }
        } catch (e: Exception) {
            Logger.w(e) { "PagerAlertAlarm: could not restore volumes / speaker" }
        }
        previousAlarmVolume = null
        previousRingVolume = null
        previousMusicVolume = null
        previousSpeakerphone = null
    }

    private fun requestAlarmAudioFocus() {
        val am = getSystemService(AudioManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs =
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                val req =
                    AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener { }
                        .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        } catch (e: Exception) {
            Logger.w(e) { "PagerAlertAlarm: audio focus request failed" }
        }
    }

    private fun abandonAudioFocus() {
        val am = getSystemService(AudioManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
            // ignore
        }
        audioFocusRequest = null
    }

    private fun buildAlarmTrack(): AudioTrack {
        val attrs =
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        val format =
            AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufSize = (minBuf * 2).coerceAtLeast(SAMPLE_RATE / 2)
        return AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    /** Square/sine hybrid at piercing Hz — harsh enough to cut through sleep. */
    private fun writeTone(track: AudioTrack, freqHz: Double, durationMs: Int) {
        if (!alarmRunning || durationMs <= 0) return
        val samples = (SAMPLE_RATE * durationMs / 1000)
        val buf = ShortArray(samples)
        val amp = (Short.MAX_VALUE * AMPLITUDE).toInt()
        for (i in 0 until samples) {
            val t = i.toDouble() / SAMPLE_RATE
            // Square-ish: sign of sine → very piercing vs soft DTMF.
            val wave = if (sin(2.0 * Math.PI * freqHz * t) >= 0) 1.0 else -1.0
            buf[i] = (amp * wave).toInt().toShort()
        }
        var offset = 0
        while (alarmRunning && offset < samples) {
            val written = track.write(buf, offset, samples - offset)
            if (written <= 0) break
            offset += written
        }
    }

    private fun writeSilence(track: AudioTrack, durationMs: Int) {
        if (!alarmRunning || durationMs <= 0) return
        val samples = (SAMPLE_RATE * durationMs / 1000)
        val buf = ShortArray(samples) // zeros
        var offset = 0
        while (alarmRunning && offset < samples) {
            val written = track.write(buf, offset, samples - offset)
            if (written <= 0) break
            offset += written
        }
    }

    private fun writeSos(track: AudioTrack, freqHz: Double) {
        fun dit() {
            writeTone(track, freqHz, MORSE_DIT_MS)
            writeSilence(track, MORSE_ELEMENT_GAP_MS)
        }
        fun dah() {
            writeTone(track, freqHz, MORSE_DAH_MS)
            writeSilence(track, MORSE_ELEMENT_GAP_MS)
        }
        // S ···
        dit()
        dit()
        dit()
        writeSilence(track, MORSE_LETTER_GAP_MS)
        // O ———
        dah()
        dah()
        dah()
        writeSilence(track, MORSE_LETTER_GAP_MS)
        // S ···
        dit()
        dit()
        dit()
    }

    /**
     * Sirène américaine type ambulance / SAMU : wail lent (balayage continu) puis
     * yelp rapide — anxiogène entre les SOS, en plus du vibreur.
     */
    private fun writeAmericanSiren(track: AudioTrack) {
        var phase = 0.0
        repeat(WAIL_CYCLES) {
            if (!alarmRunning) return
            phase = writeFreqSweep(track, FREQ_WAIL_LOW_HZ, FREQ_WAIL_HIGH_HZ, WAIL_HALF_MS, phase)
            phase = writeFreqSweep(track, FREQ_WAIL_HIGH_HZ, FREQ_WAIL_LOW_HZ, WAIL_HALF_MS, phase)
        }
        repeat(YELP_CYCLES) {
            if (!alarmRunning) return
            phase = writeFreqSweep(track, FREQ_WAIL_LOW_HZ, FREQ_WAIL_HIGH_HZ, YELP_HALF_MS, phase)
            phase = writeFreqSweep(track, FREQ_WAIL_HIGH_HZ, FREQ_WAIL_LOW_HZ, YELP_HALF_MS, phase)
        }
    }

    /**
     * Balayage de fréquence continu (square) — [phaseRadians] évite les clics entre
     * segments. Retourne la phase à la fin du segment.
     */
    private fun writeFreqSweep(
        track: AudioTrack,
        freqStartHz: Double,
        freqEndHz: Double,
        durationMs: Int,
        phaseRadians: Double,
    ): Double {
        if (!alarmRunning || durationMs <= 0) return phaseRadians
        val samples = SAMPLE_RATE * durationMs / 1000
        val amp = (Short.MAX_VALUE * AMPLITUDE).toInt()
        val buf = ShortArray(SWEEP_CHUNK_SAMPLES)
        var phase = phaseRadians
        var done = 0
        while (alarmRunning && done < samples) {
            val n = minOf(SWEEP_CHUNK_SAMPLES, samples - done)
            for (i in 0 until n) {
                val t = (done + i).toDouble() / samples
                val freq = freqStartHz + (freqEndHz - freqStartHz) * t
                phase += 2.0 * Math.PI * freq / SAMPLE_RATE
                if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI
                val wave = if (sin(phase) >= 0) 1.0 else -1.0
                buf[i] = (amp * wave).toInt().toShort()
            }
            var offset = 0
            while (alarmRunning && offset < n) {
                val written = track.write(buf, offset, n - offset)
                if (written <= 0) return phase
                offset += written
            }
            done += n
        }
        return phase
    }

    private fun startVibration() {
        val vibrator = vibrator()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Amplitude max (255) sur chaque pulse — réveil tactile fort.
            vibrator.vibrate(VibrationEffect.createWaveform(SOS_VIBRATION_TIMINGS, SOS_VIBRATION_AMPLITUDES, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(SOS_VIBRATION_TIMINGS, 0)
        }
    }

    private fun stopVibration() {
        vibrator().cancel()
    }

    private fun vibrator(): Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        @Suppress("DEPRECATION")
        val flags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                PowerManager.PARTIAL_WAKE_LOCK
            } else {
                // Réveil écran sur vieux OEM (Crosscall / Android 10).
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
            }
        wakeLock =
            pm.newWakeLock(flags, "GerMaCrise:PagerAlertAlarm").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
    }

    private fun launchFullScreen(event: IncomingPagerAlertEvent) {
        // App already showing Compose overlay — do not stack a second full-screen Activity.
        if (AndroidIncomingPagerAlertAlarmer.isAppInForeground()) {
            Logger.i { "PagerAlertAlarm: skip Activity launch (overlay foreground)" }
            return
        }
        val activityIntent = fullScreenActivityIntent(event)
        val pending =
            PendingIntent.getActivity(
                this,
                NOTIFICATION_ID,
                activityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        // Crosscall / OEM: PendingIntent.send() is more reliable than startActivity from FGS.
        val launch = {
            try {
                pending.send()
                Logger.i { "PagerAlertAlarm: PendingIntent.send OK" }
            } catch (e: Exception) {
                Logger.w(e) { "PagerAlertAlarm: PendingIntent.send failed" }
                try {
                    startActivity(activityIntent)
                    Logger.i { "PagerAlertAlarm: startActivity OK" }
                } catch (e2: Exception) {
                    Logger.e(e2) { "PagerAlertAlarm: startActivity failed (tap notification for red UI)" }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            launch()
        } else {
            Handler(Looper.getMainLooper()).post(launch)
        }
    }

    private fun fullScreenActivityIntent(event: IncomingPagerAlertEvent): Intent =
        Intent(this, PagerAlertAlarmActivity::class.java).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtras(eventExtras(event))
        }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel =
            NotificationChannel(
                    CHANNEL_ID,
                    getString(Res.string.bipper_incoming_alarm_channel),
                    NotificationManager.IMPORTANCE_HIGH,
                )
                .apply {
                    description = getString(Res.string.bipper_incoming_alarm_channel)
                    enableLights(true)
                    enableVibration(true)
                    setBypassDnd(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    // Morse is played by the service ToneGenerator — mute channel sound.
                    setSound(null, null)
                }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(event: IncomingPagerAlertEvent): Notification {
        val fullScreen =
            PendingIntent.getActivity(
                this,
                NOTIFICATION_ID,
                fullScreenActivityIntent(event),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val title = getString(Res.string.bipper_incoming_title)
        val body =
            event.alertText.ifBlank { event.wireText }.ifBlank { getString(Res.string.bipper_incoming_notification) }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(drawable.meshtastic_ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${event.kindWire.uppercase()}\n$body"))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            // CALL category: OEMs treat full-screen intents closer to incoming-call / FR-Alerte.
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val ACTION_START = "org.meshtastic.app.pager.START"
        const val ACTION_STOP = "org.meshtastic.app.pager.STOP"
        /** New id: mute channel sound (Morse via ToneGenerator); previous channels kept looping raw. */
        const val CHANNEL_ID = "gaulix_fr_alerte_v3"
        const val NOTIFICATION_ID = 0x50414745 // 'PAGE'

        const val EXTRA_WIRE = "wire"
        const val EXTRA_KIND = "kind"
        const val EXTRA_ALERT_ID = "alert_id"
        const val EXTRA_TEXT = "text"
        const val EXTRA_SENDER = "sender"
        const val EXTRA_FROM = "from"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_CONTACT = "contact"

        private const val NO_ALERT_ID = -1

        /** 22.05 kHz — enough for piercing 3 kHz square, lighter CPU. */
        private const val SAMPLE_RATE = 22_050
        /** Near-full scale — anxiogène / réveil profond. */
        private const val AMPLITUDE = 0.95

        /** Morse piercing (bipper Gaulix). */
        private const val FREQ_PIERCING_HZ = 3000.0

        /**
         * Sirène US ambulance / SAMU — bande audible forte (pas le 3 kHz Morse) pour
         * bien se distinguer du SOS tout en restant anxiogène.
         */
        private const val FREQ_WAIL_LOW_HZ = 700.0
        private const val FREQ_WAIL_HIGH_HZ = 1600.0

        /** Morse rapide (unité ~90 ms) — urgent, pas « détendu ». */
        private const val MORSE_UNIT_MS = 90
        private const val MORSE_DIT_MS = MORSE_UNIT_MS
        private const val MORSE_DAH_MS = MORSE_UNIT_MS * 3
        private const val MORSE_ELEMENT_GAP_MS = MORSE_UNIT_MS
        private const val MORSE_LETTER_GAP_MS = MORSE_UNIT_MS * 2
        private const val MORSE_WORD_GAP_MS = MORSE_UNIT_MS * 3

        /** Wail lent (~3,2 s aller-retour) puis yelp rapide (~0,5 s). */
        private const val WAIL_HALF_MS = 1600
        private const val WAIL_CYCLES = 2
        private const val YELP_HALF_MS = 250
        private const val YELP_CYCLES = 6
        private const val SWEEP_CHUNK_SAMPLES = 2048

        /**
         * Vibration forte : SOS puis rafale continue. timings = [delay, on, off, …],
         * amplitudes 255 = max (API 26+).
         */
        private val SOS_VIBRATION_TIMINGS: LongArray =
            longArrayOf(
                0,
                // S
                MORSE_DIT_MS.toLong(),
                MORSE_ELEMENT_GAP_MS.toLong(),
                MORSE_DIT_MS.toLong(),
                MORSE_ELEMENT_GAP_MS.toLong(),
                MORSE_DIT_MS.toLong(),
                MORSE_LETTER_GAP_MS.toLong(),
                // O
                MORSE_DAH_MS.toLong(),
                MORSE_ELEMENT_GAP_MS.toLong(),
                MORSE_DAH_MS.toLong(),
                MORSE_ELEMENT_GAP_MS.toLong(),
                MORSE_DAH_MS.toLong(),
                MORSE_LETTER_GAP_MS.toLong(),
                // S
                MORSE_DIT_MS.toLong(),
                MORSE_ELEMENT_GAP_MS.toLong(),
                MORSE_DIT_MS.toLong(),
                MORSE_ELEMENT_GAP_MS.toLong(),
                MORSE_DIT_MS.toLong(),
                MORSE_WORD_GAP_MS.toLong(),
                // Rafale « panique » (sirène tactile, en parallèle du wail audio)
                200,
                60,
                200,
                60,
                200,
                60,
                400,
                80,
            )

        private val SOS_VIBRATION_AMPLITUDES: IntArray =
            IntArray(SOS_VIBRATION_TIMINGS.size) { idx -> if (idx % 2 == 1) 255 else 0 }

        fun start(context: Context, event: IncomingPagerAlertEvent) {
            val intent =
                Intent(context, PagerAlertAlarmService::class.java).apply {
                    action = ACTION_START
                    putExtras(eventExtras(event))
                }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            PagerAlertAlarmScheduler.cancel(context.applicationContext)
            val intent = Intent(context, PagerAlertAlarmService::class.java).apply { action = ACTION_STOP }
            // startService is enough to deliver STOP even if not yet foregrounded
            context.startService(intent)
        }

        fun eventExtras(event: IncomingPagerAlertEvent): android.os.Bundle =
            android.os.Bundle().apply {
                putString(EXTRA_WIRE, event.wireText)
                putString(EXTRA_KIND, event.kindWire)
                putInt(EXTRA_ALERT_ID, event.alertId?.toInt() ?: NO_ALERT_ID)
                putString(EXTRA_TEXT, event.alertText)
                putString(EXTRA_SENDER, event.senderName)
                putString(EXTRA_FROM, event.fromNodeId)
                putInt(EXTRA_CHANNEL, event.channelIndex)
                putString(EXTRA_CONTACT, event.contactKey)
            }

        fun parseEvent(intent: Intent?): IncomingPagerAlertEvent? {
            if (intent == null) return null
            val wire = intent.getStringExtra(EXTRA_WIRE) ?: return null
            val kind = intent.getStringExtra(EXTRA_KIND) ?: return null
            val id = intent.getIntExtra(EXTRA_ALERT_ID, NO_ALERT_ID)
            return IncomingPagerAlertEvent(
                wireText = wire,
                kindWire = kind,
                alertId = id.takeIf { it > 0 }?.toUInt(),
                alertText = intent.getStringExtra(EXTRA_TEXT).orEmpty(),
                senderName = intent.getStringExtra(EXTRA_SENDER).orEmpty(),
                fromNodeId = intent.getStringExtra(EXTRA_FROM).orEmpty(),
                channelIndex = intent.getIntExtra(EXTRA_CHANNEL, 0),
                contactKey = intent.getStringExtra(EXTRA_CONTACT).orEmpty(),
            )
        }
    }
}
