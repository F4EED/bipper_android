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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.meshtastic.core.domain.bipper.formatPagerAck
import org.meshtastic.core.model.ContactKey
import org.meshtastic.core.model.util.getChannel
import org.meshtastic.core.repository.IncomingPagerAlertEvent
import org.meshtastic.core.repository.RadioConfigRepository
import org.meshtastic.core.repository.usecase.SendMessageUseCase
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_incoming_ack_button
import org.meshtastic.core.resources.bipper_incoming_ack_failed
import org.meshtastic.core.resources.bipper_incoming_ack_sending
import org.meshtastic.core.resources.bipper_incoming_from
import org.meshtastic.proto.ChannelSet

private val BurningRed = Color(0xFFB71C1C)
private val EyeYellow = Color(0xFFFFFF00)
private val ButtonYellow = Color(0xFFFFEB3B)

/**
 * In-app full-screen red alert UI. Reliable on OEMs (e.g. Crosscall) that block
 * [PagerAlertAlarmActivity] starts from a foreground service and mute high-rate notifications.
 */
@Composable
fun IncomingPagerAlertOverlay(alarmer: AndroidIncomingPagerAlertAlarmer = koinInject()) {
    val event by alarmer.activeAlert.collectAsStateWithLifecycle()
    val active = event ?: return
    IncomingPagerAlertDialog(
        event = active,
        onSilence = { alarmer.silence() },
        onAcked = { alarmer.clear() },
    )
}

@Composable
private fun IncomingPagerAlertDialog(
    event: IncomingPagerAlertEvent,
    onSilence: () -> Unit,
    onAcked: () -> Unit,
) {
    val sendMessageUseCase: SendMessageUseCase = koinInject()
    val radioConfigRepository: RadioConfigRepository = koinInject()
    val scope = rememberCoroutineScope()
    var ackBusy by remember { mutableStateOf(false) }
    var ackError by remember { mutableStateOf<String?>(null) }
    val body = event.alertText.ifBlank { event.wireText }
    val kind = event.kindWire.uppercase()
    val fromLabel =
        if (event.senderName.isNotBlank()) {
            stringResource(Res.string.bipper_incoming_from, event.senderName)
        } else {
            ""
        }
    val ackLabel = stringResource(Res.string.bipper_incoming_ack_button)
    val ackSendingLabel = stringResource(Res.string.bipper_incoming_ack_sending)
    val ackFailedLabel = stringResource(Res.string.bipper_incoming_ack_failed)

    Dialog(
        onDismissRequest = {},
        properties =
        DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier.fillMaxSize().background(BurningRed),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = kind,
                    color = EyeYellow,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                event.alertId?.let { id ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "#$id",
                        color = EyeYellow,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
                if (fromLabel.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = fromLabel,
                        color = EyeYellow,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    text = body,
                    color = EyeYellow,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(40.dp))
                Button(
                    onClick = {
                        if (ackBusy) return@Button
                        ackBusy = true
                        ackError = null
                        // Stop siren on first tap (do not wait for mesh ACK round-trip).
                        onSilence()
                        scope.launch {
                            val ok =
                                sendPagerAck(
                                    sendMessageUseCase = sendMessageUseCase,
                                    radioConfigRepository = radioConfigRepository,
                                    alertId = event.alertId,
                                    alertText = event.alertText,
                                    fallbackChannel = event.channelIndex,
                                )
                            if (ok) {
                                onAcked()
                            } else {
                                ackError = ackFailedLabel
                                ackBusy = false
                            }
                        }
                    },
                    enabled = !ackBusy,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    colors =
                    ButtonDefaults.buttonColors(
                        containerColor = ButtonYellow,
                        contentColor = BurningRed,
                        disabledContainerColor = ButtonYellow.copy(alpha = 0.7f),
                        disabledContentColor = BurningRed,
                    ),
                ) {
                    Text(
                        text = if (ackBusy) ackSendingLabel else ackLabel,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                ackError?.let { err ->
                    Spacer(Modifier.height(16.dp))
                    Text(text = err, color = EyeYellow, fontSize = 16.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private suspend fun sendPagerAck(
    sendMessageUseCase: SendMessageUseCase,
    radioConfigRepository: RadioConfigRepository,
    alertId: UInt?,
    alertText: String,
    fallbackChannel: Int,
): Boolean =
    try {
        val channelSet = radioConfigRepository.channelSetFlow.first()
        val alerteIndex = findAlerteChannelIndex(channelSet) ?: fallbackChannel
        val ackWire = formatPagerAck(alertId = alertId, text = alertText)
        sendMessageUseCase(ackWire, ContactKey.broadcast(alerteIndex).value)
        true
    } catch (e: Exception) {
        Logger.e(e) { "PagerAlertAlarm: overlay ACK send failed" }
        false
    }

private fun findAlerteChannelIndex(channelSet: ChannelSet): Int? {
    for (index in channelSet.settings.indices) {
        val name = channelSet.getChannel(index)?.name ?: channelSet.settings[index].name
        if (name.equals("Alerte", ignoreCase = true)) {
            return index
        }
    }
    return null
}
