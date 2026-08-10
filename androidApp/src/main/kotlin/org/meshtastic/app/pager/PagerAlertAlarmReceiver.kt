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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log

/**
 * Fired by [PagerAlertAlarmScheduler] via [android.app.AlarmManager.setAlarmClock].
 * Starts the siren service and the lock-screen full-screen UI (FR-Alerte style).
 */
class PagerAlertAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_FIRE) return
        val event = PagerAlertAlarmService.parseEvent(intent) ?: return
        Log.e(TAG, "AlarmClock FIRE kind=${event.kindWire} id=${event.alertId}")

        val app = context.applicationContext
        val pm = app.getSystemService(PowerManager::class.java)
        val wakeLock =
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GerMaCrise:PagerAlertAlarmClock")?.apply {
                setReferenceCounted(false)
                acquire(60_000L)
            }
        try {
            PagerAlertAlarmService.start(app, event)
            // If GerMaCrise is already visible, Compose overlay owns the UI — skip second window.
            if (AndroidIncomingPagerAlertAlarmer.isAppInForeground()) {
                Log.e(TAG, "AlarmClock FIRE skipped Activity (overlay foreground)")
            } else {
                app.startActivity(
                    Intent(app, PagerAlertAlarmActivity::class.java).apply {
                        flags =
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                Intent.FLAG_ACTIVITY_NO_USER_ACTION
                        putExtras(PagerAlertAlarmService.eventExtras(event))
                    },
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "AlarmClock fire UI/service failed", e)
        } finally {
            try {
                if (wakeLock?.isHeld == true) wakeLock.release()
            } catch (_: Exception) {
                // ignore
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "org.meshtastic.app.pager.ALARM_CLOCK_FIRE"
        private const val TAG = "PagerAlertAlarm"
    }
}
