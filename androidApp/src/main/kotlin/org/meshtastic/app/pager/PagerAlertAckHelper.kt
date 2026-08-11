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

import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.first
import org.meshtastic.core.domain.bipper.formatPagerAck
import org.meshtastic.core.domain.bipper.isBipperHardwareModelName
import org.meshtastic.core.model.ContactKey
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.core.model.util.getChannel
import org.meshtastic.core.repository.IncomingPagerAlertEvent
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.RadioConfigRepository
import org.meshtastic.core.repository.usecase.SendMessageUseCase
import org.meshtastic.proto.ChannelSet

/**
 * ACK lecture aligné firmware bouton bipper.
 *
 * - Bipper connecté : `#ack` local → [acknowledgeAlert] (broadcast Alerte + DM émetteur +
 *   coupe buzzer / GPS Fr_Balise) — même procédure que l’appui bouton.
 * - Sinon (radio sans GaulixPager) : `Pager ACK` broadcast canal Alerte + DM direct vers
 *   l’émetteur depuis le téléphone.
 */
internal suspend fun sendIncomingPagerAck(
    sendMessageUseCase: SendMessageUseCase,
    radioConfigRepository: RadioConfigRepository,
    nodeRepository: NodeRepository,
    event: IncomingPagerAlertEvent,
): Boolean =
    try {
        val our = nodeRepository.ourNodeInfo.value
        if (our != null && isBipperHardwareModelName(our.user.hw_model.name)) {
            val selfKey = NodeAddress.ByNum(our.num).toContactKey(channel = 0).value
            sendMessageUseCase(LOCAL_ACK_COMMAND, selfKey)
            Logger.i { "PagerAlertAlarm: #ack local → bip (simule bouton / ACK mesh firmware)" }
            return true
        }

        val channelSet = radioConfigRepository.channelSetFlow.first()
        val alerteIndex = findAlerteChannelIndex(channelSet) ?: event.channelIndex
        val ackWire = formatPagerAck(alertId = event.alertId, text = event.alertText)

        // Broadcast coordinateur (Gestion des alertes).
        sendMessageUseCase(ackWire, ContactKey.broadcast(alerteIndex).value)

        // DM direct vers l’émetteur (comme sendAckDm firmware).
        val emitterId = event.fromNodeId.trim()
        if (emitterId.isNotEmpty() && emitterId != NodeAddress.ID_BROADCAST) {
            val dest = NodeAddress.fromString(emitterId)
            if (dest is NodeAddress.ByNum) {
                sendMessageUseCase(ackWire, dest.toContactKey(NodeAddress.PKC_CHANNEL_INDEX).value)
                Logger.i { "PagerAlertAlarm: ACK DM → émetteur $emitterId" }
            }
        }
        true
    } catch (e: Exception) {
        Logger.e(e) { "PagerAlertAlarm: ACK send failed" }
        false
    }

internal fun findAlerteChannelIndex(channelSet: ChannelSet): Int? {
    for (index in channelSet.settings.indices) {
        val name = channelSet.getChannel(index)?.name ?: channelSet.settings[index].name
        if (name.equals("Alerte", ignoreCase = true)) {
            return index
        }
    }
    return null
}

/** Commande locale firmware GaulixPagerModule — équivalent appui bouton. */
internal const val LOCAL_ACK_COMMAND = "#ack"
