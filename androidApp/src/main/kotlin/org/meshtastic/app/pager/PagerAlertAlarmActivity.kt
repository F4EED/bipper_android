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

import android.app.KeyguardManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.meshtastic.core.domain.bipper.formatPagerAck
import org.meshtastic.core.model.ContactKey
import org.meshtastic.core.model.util.getChannel
import org.meshtastic.core.repository.RadioConfigRepository
import org.meshtastic.core.repository.usecase.SendMessageUseCase
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_incoming_ack_button
import org.meshtastic.core.resources.bipper_incoming_ack_failed
import org.meshtastic.core.resources.bipper_incoming_ack_sending
import org.meshtastic.core.resources.bipper_incoming_from
import org.meshtastic.core.resources.bipper_incoming_title
import org.meshtastic.core.resources.getString
import org.meshtastic.proto.ChannelSet

/**
 * Full-screen lockscreen UI for an incoming Gaulix pager alert: burning red background, yellow text, ACK button.
 * Closing without ACK leaves [PagerAlertAlarmService] running (sound continues).
 */
class PagerAlertAlarmActivity : AppCompatActivity() {

    private val sendMessageUseCase: SendMessageUseCase by inject()
    private val radioConfigRepository: RadioConfigRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        turnScreenOnAndDismissKeyguard()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())

        val kind =
            intent.getStringExtra(PagerAlertAlarmService.EXTRA_KIND).orEmpty().uppercase().ifBlank {
                getString(Res.string.bipper_incoming_title)
            }
        val alertId = intent.getIntExtra(PagerAlertAlarmService.EXTRA_ALERT_ID, -1).takeIf { it > 0 }
        val text = intent.getStringExtra(PagerAlertAlarmService.EXTRA_TEXT).orEmpty()
        val wire = intent.getStringExtra(PagerAlertAlarmService.EXTRA_WIRE).orEmpty()
        val sender = intent.getStringExtra(PagerAlertAlarmService.EXTRA_SENDER).orEmpty()
        val channelIndex = intent.getIntExtra(PagerAlertAlarmService.EXTRA_CHANNEL, 0)
        val displayBody = text.ifBlank { wire }

        setContentView(buildAlertUi(kind, alertId, displayBody, sender, text, channelIndex))
    }

    private fun buildAlertUi(
        kind: String,
        alertId: Int?,
        body: String,
        sender: String,
        ackText: String,
        channelIndex: Int,
    ): ViewGroup {
        val burningRed = Color.parseColor("#B71C1C")
        val eyeYellow = Color.parseColor("#FFFF00")
        val buttonYellow = Color.parseColor("#FFEB3B")
        val pad = dp(24)

        val root =
            ScrollView(this).apply {
                setBackgroundColor(burningRed)
                isFillViewport = true
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
            }

        val column =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(pad, dp(48), pad, dp(48))
                layoutParams =
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }

        column.addView(
            TextView(this).apply {
                text = kind
                setTextColor(eyeYellow)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 42f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            },
        )

        if (alertId != null) {
            column.addView(
                TextView(this).apply {
                    text = "#$alertId"
                    setTextColor(eyeYellow)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                },
            )
        }

        if (sender.isNotBlank()) {
            column.addView(
                TextView(this).apply {
                    text = getString(Res.string.bipper_incoming_from, sender)
                    setTextColor(eyeYellow)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(16), 0, 0)
                },
            )
        }

        column.addView(
            TextView(this).apply {
                text = body
                setTextColor(eyeYellow)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(28), 0, dp(40))
            },
        )

        val errorView =
            TextView(this).apply {
                setTextColor(eyeYellow)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                visibility = android.view.View.GONE
                setPadding(0, dp(16), 0, 0)
            }

        val ackButton =
            Button(this).apply {
                text = getString(Res.string.bipper_incoming_ack_button)
                setBackgroundColor(buttonYellow)
                setTextColor(burningRed)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams =
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply {
                        topMargin = dp(8)
                    }
                setOnClickListener {
                    isEnabled = false
                    text = getString(Res.string.bipper_incoming_ack_sending)
                    errorView.visibility = android.view.View.GONE
                    // Stop siren on first tap (do not wait for mesh ACK).
                    PagerAlertAlarmService.stop(applicationContext)
                    lifecycleScope.launch {
                        val ok = sendAckAndFinish(alertId?.toUInt(), ackText, channelIndex)
                        if (!ok) {
                            errorView.text = getString(Res.string.bipper_incoming_ack_failed)
                            errorView.visibility = android.view.View.VISIBLE
                            isEnabled = true
                            text = getString(Res.string.bipper_incoming_ack_button)
                        }
                    }
                }
            }

        column.addView(ackButton)
        column.addView(errorView)
        root.addView(column)
        return root
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun turnScreenOnAndDismissKeyguard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val keyguard = getSystemService(KeyguardManager::class.java)
            keyguard?.requestDismissKeyguard(this, null)
        }
    }

    /** Sends `Pager ACK alerte …` on the Alerte channel (fallback: RX channel), then closes UI. */
    private suspend fun sendAckAndFinish(alertId: UInt?, alertText: String, fallbackChannel: Int): Boolean =
        try {
            val channelSet = radioConfigRepository.channelSetFlow.first()
            val alerteIndex = findAlerteChannelIndex(channelSet) ?: fallbackChannel
            val ackWire = formatPagerAck(alertId = alertId, text = alertText)
            sendMessageUseCase(ackWire, ContactKey.broadcast(alerteIndex).value)
            finish()
            true
        } catch (e: Exception) {
            Logger.e(e) { "PagerAlertAlarm: ACK send failed" }
            false
        }

    companion object {
        fun findAlerteChannelIndex(channelSet: ChannelSet): Int? {
            for (index in channelSet.settings.indices) {
                val name = channelSet.getChannel(index)?.name ?: channelSet.settings[index].name
                if (name.equals("Alerte", ignoreCase = true)) {
                    return index
                }
            }
            return null
        }
    }
}
