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

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import org.meshtastic.core.repository.IncomingPagerAlertEvent

/**
 * FR-Alerte-style wake: [AlarmManager.setAlarmClock] is whitelisted by OEMs (Crosscall, etc.)
 * to break through Doze, silent mode policies, and background-activity blocks that plain
 * FGS + fullScreenIntent often hit.
 */
object PagerAlertAlarmScheduler {
    private const val TAG = "PagerAlertAlarm"
    private const val REQ_SHOW = 0x50414753 // 'PAGS'
    private const val REQ_FIRE = 0x50414746 // 'PAGF'
    private const val FIRE_DELAY_MS = 300L

    fun schedule(context: Context, event: IncomingPagerAlertEvent) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(AlarmManager::class.java) ?: return

        val showIntent =
            PendingIntent.getActivity(
                app,
                REQ_SHOW,
                Intent(app, PagerAlertAlarmActivity::class.java).apply {
                    flags =
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    putExtras(PagerAlertAlarmService.eventExtras(event))
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val fireIntent =
            PendingIntent.getBroadcast(
                app,
                REQ_FIRE,
                Intent(app, PagerAlertAlarmReceiver::class.java).apply {
                    action = PagerAlertAlarmReceiver.ACTION_FIRE
                    putExtras(PagerAlertAlarmService.eventExtras(event))
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val triggerAt = System.currentTimeMillis() + FIRE_DELAY_MS
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                Log.e(TAG, "SCHEDULE_EXACT_ALARM not granted — falling back to setAlarmClock anyway")
            }
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showIntent), fireIntent)
            Log.e(TAG, "AlarmClock scheduled at +${FIRE_DELAY_MS}ms")
        } catch (e: Exception) {
            Log.e(TAG, "setAlarmClock failed", e)
        }
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(AlarmManager::class.java) ?: return
        val fireIntent =
            PendingIntent.getBroadcast(
                app,
                REQ_FIRE,
                Intent(app, PagerAlertAlarmReceiver::class.java).apply {
                    action = PagerAlertAlarmReceiver.ACTION_FIRE
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        try {
            alarmManager.cancel(fireIntent)
        } catch (e: Exception) {
            Log.e(TAG, "cancel AlarmClock failed", e)
        }
    }
}
