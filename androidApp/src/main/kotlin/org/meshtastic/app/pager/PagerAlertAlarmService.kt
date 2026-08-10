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
import android.content.ContentResolver.SCHEME_ANDROID_RESOURCE
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import co.touchlab.kermit.Logger
import org.meshtastic.core.repository.IncomingPagerAlertEvent
import org.meshtastic.core.resources.R.drawable
import org.meshtastic.core.resources.R.raw
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_incoming_alarm_channel
import org.meshtastic.core.resources.bipper_incoming_notification
import org.meshtastic.core.resources.bipper_incoming_title
import org.meshtastic.core.resources.getString

/**
 * Foreground alarm: looping [raw.meshtastic_alert] + vibration until [ACTION_STOP] (ACK from full-screen UI).
 * Posts a high-priority notification with [NotificationCompat.Builder.setFullScreenIntent].
 */
class PagerAlertAlarmService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var previousAlarmVolume: Int? = null
    private var activeEvent: IncomingPagerAlertEvent? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAlarmAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val event = intent?.toEvent() ?: activeEvent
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
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
            // already stopped
        }
        mediaPlayer?.release()
        mediaPlayer = null
        stopVibration()
        restoreAlarmVolume()
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
        activeEvent = null
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun startAlarmSound() {
        if (mediaPlayer != null) return
        val audioManager = getSystemService(AudioManager::class.java) ?: return
        try {
            previousAlarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            audioManager.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                0,
            )
        } catch (e: Exception) {
            Logger.w(e) { "PagerAlertAlarm: could not boost STREAM_ALARM volume" }
        }
        val uri = "${SCHEME_ANDROID_RESOURCE}://$packageName/${raw.meshtastic_alert}".toUri()
        try {
            mediaPlayer =
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    setDataSource(this@PagerAlertAlarmService, uri)
                    isLooping = true
                    prepare()
                    start()
                }
        } catch (e: Exception) {
            Logger.e(e) { "PagerAlertAlarm: MediaPlayer failed" }
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }

    private fun restoreAlarmVolume() {
        val previous = previousAlarmVolume ?: return
        previousAlarmVolume = null
        try {
            getSystemService(AudioManager::class.java)?.setStreamVolume(AudioManager.STREAM_ALARM, previous, 0)
        } catch (e: Exception) {
            Logger.w(e) { "PagerAlertAlarm: could not restore STREAM_ALARM volume" }
        }
    }

    private fun startVibration() {
        val vibrator = vibrator()
        val pattern = longArrayOf(0, 800, 400, 800, 400)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, 0)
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
        wakeLock =
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GerMaCrise:PagerAlertAlarm").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
    }

    private fun launchFullScreen(event: IncomingPagerAlertEvent) {
        val activityIntent =
            Intent(this, PagerAlertAlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtras(eventExtras(event))
            }
        try {
            startActivity(activityIntent)
        } catch (e: Exception) {
            Logger.w(e) { "PagerAlertAlarm: startActivity failed (fullScreenIntent still posted)" }
        }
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
                    val alertSoundUri = "${SCHEME_ANDROID_RESOURCE}://$packageName/${raw.meshtastic_alert}".toUri()
                    setSound(
                        alertSoundUri,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(event: IncomingPagerAlertEvent): Notification {
        val fullScreen =
            PendingIntent.getActivity(
                this,
                NOTIFICATION_ID,
                Intent(this, PagerAlertAlarmActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtras(eventExtras(event))
                },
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
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .build()
    }

    companion object {
        const val ACTION_START = "org.meshtastic.app.pager.START"
        const val ACTION_STOP = "org.meshtastic.app.pager.STOP"
        const val CHANNEL_ID = "gaulix_pager_incoming_alerts"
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

        fun start(context: Context, event: IncomingPagerAlertEvent) {
            val intent =
                Intent(context, PagerAlertAlarmService::class.java).apply {
                    action = ACTION_START
                    putExtras(eventExtras(event))
                }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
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

        private fun Intent.toEvent(): IncomingPagerAlertEvent? {
            val wire = getStringExtra(EXTRA_WIRE) ?: return null
            val kind = getStringExtra(EXTRA_KIND) ?: return null
            val id = getIntExtra(EXTRA_ALERT_ID, NO_ALERT_ID)
            return IncomingPagerAlertEvent(
                wireText = wire,
                kindWire = kind,
                alertId = id.takeIf { it > 0 }?.toUInt(),
                alertText = getStringExtra(EXTRA_TEXT).orEmpty(),
                senderName = getStringExtra(EXTRA_SENDER).orEmpty(),
                fromNodeId = getStringExtra(EXTRA_FROM).orEmpty(),
                channelIndex = getIntExtra(EXTRA_CHANNEL, 0),
                contactKey = getStringExtra(EXTRA_CONTACT).orEmpty(),
            )
        }
    }
}
