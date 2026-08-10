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

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.annotation.Single
import org.meshtastic.app.MainActivity
import org.meshtastic.core.repository.IncomingPagerAlertAlarmer
import org.meshtastic.core.repository.IncomingPagerAlertEvent

@Single(binds = [IncomingPagerAlertAlarmer::class])
class AndroidIncomingPagerAlertAlarmer(private val context: Context) : IncomingPagerAlertAlarmer {
    private val _activeAlert = MutableStateFlow<IncomingPagerAlertEvent?>(null)
    val activeAlert: StateFlow<IncomingPagerAlertEvent?> = _activeAlert.asStateFlow()

    override fun onIncomingAlert(event: IncomingPagerAlertEvent) {
        Log.e(TAG, "incoming #${event.kindWire} id=${event.alertId} from=${event.fromNodeId}")
        Logger.i {
            "PagerAlertAlarm: incoming #${event.kindWire} id=${event.alertId} from=${event.fromNodeId}"
        }
        _activeAlert.value = event
        bringAppToForeground()
        // Siren always.
        PagerAlertAlarmService.start(context.applicationContext, event)
        // Avoid double UI (overlay + Activity): AlarmClock only when app is in background.
        if (!isAppInForeground()) {
            PagerAlertAlarmScheduler.schedule(context.applicationContext, event)
        } else {
            PagerAlertAlarmScheduler.cancel(context.applicationContext)
            Log.e(TAG, "app foreground — overlay only (no AlarmClock Activity)")
        }
    }

    /** Stop siren immediately (first tap). Keeps the red UI until [clear]. */
    fun silence() {
        PagerAlertAlarmScheduler.cancel(context.applicationContext)
        PagerAlertAlarmService.stop(context.applicationContext)
    }

    fun clear() {
        _activeAlert.value = null
        silence()
    }

    private fun bringAppToForeground() {
        try {
            val intent =
                Intent(context, MainActivity::class.java).apply {
                    flags =
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_NO_USER_ACTION
                }
            context.applicationContext.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "bringAppToForeground failed", e)
        }
    }

    companion object {
        private const val TAG = "PagerAlertAlarm"

        fun isAppInForeground(): Boolean =
            try {
                ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            } catch (_: Exception) {
                false
            }
    }
}
