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
package org.meshtastic.feature.settings.bipper

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.nowSeconds
import org.meshtastic.core.domain.bipper.PagerAck
import org.meshtastic.core.domain.bipper.PagerAlertKind
import org.meshtastic.core.domain.bipper.PagerAlertPayload
import org.meshtastic.core.domain.bipper.formatPagerAlertCommand
import org.meshtastic.core.domain.bipper.parseAffiliationInput
import org.meshtastic.core.domain.bipper.parsePagerAck
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.ContactKey
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.core.model.util.getChannel
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.PacketRepository
import org.meshtastic.core.repository.RadioConfigRepository
import org.meshtastic.core.repository.RadioController
import org.meshtastic.core.repository.usecase.SendMessageUseCase
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_send_need_node
import org.meshtastic.core.resources.bipper_send_need_text
import org.meshtastic.core.resources.bipper_send_no_alerte_channel
import org.meshtastic.core.resources.bipper_send_sent
import org.meshtastic.core.resources.bipper_toast_not_connected
import org.meshtastic.core.ui.util.SnackbarManager
import org.meshtastic.core.ui.viewmodel.safeLaunch
import org.meshtastic.core.ui.viewmodel.stateInWhileSubscribed
import org.meshtastic.proto.ChannelSet
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

enum class BipperDestMode {
    ALERTE_CHANNEL,
    DIRECT,
}

enum class BipperAlertManageTab {
    REPORT,
    MESSAGE,
    ALERTS,
    ACKS,
}

data class BipperAckRow(
    val packetId: Int,
    val fromNodeNum: Int,
    val fromName: String,
    val ack: PagerAck,
    val receivedTimeMs: Long,
)

data class BipperAlertSendUiState(
    val selectedTab: BipperAlertManageTab = BipperAlertManageTab.REPORT,
    val kind: PagerAlertKind = PagerAlertKind.ALERTE,
    val alertIdText: String = "",
    val text: String = "",
    val affiliation: String = "",
    val destMode: BipperDestMode = BipperDestMode.ALERTE_CHANNEL,
    val directNodeNum: Int? = null,
    val alerteChannelIndex: Int? = null,
    val peerNodes: List<Node> = emptyList(),
    val isConnected: Boolean = false,
    val busy: Boolean = false,
    val emittedAlerts: List<EmittedAlertRecord> = emptyList(),
    val acks: List<BipperAckRow> = emptyList(),
) {
    val preview: String
        get() {
            val parsedId = alertIdText.trim().toUIntOrNull()
            return formatPagerAlertCommand(
                PagerAlertPayload(
                    kind = kind,
                    alertId = parsedId?.takeIf { it > 0u },
                    text = if (kind == PagerAlertKind.FIN) "" else text,
                    affiliations = parseAffiliationInput(affiliation),
                ),
            )
        }
}

@KoinViewModel
class BipperAlertSendViewModel(
    private val sendMessageUseCase: SendMessageUseCase,
    private val nodeRepository: NodeRepository,
    private val radioConfigRepository: RadioConfigRepository,
    private val radioController: RadioController,
    private val packetRepository: PacketRepository,
    private val alertHistoryStore: BipperAlertHistoryStore,
    private val snackbarManager: SnackbarManager,
) : ViewModel() {
    private val formState = MutableStateFlow(BipperAlertSendUiState())
    private val acksState = MutableStateFlow<List<BipperAckRow>>(emptyList())

    private val alerteChannelIndex =
        radioConfigRepository.channelSetFlow
            .map { findAlerteChannelIndex(it) }
            .stateInWhileSubscribed(initialValue = null)

    private val peerNodes =
        combine(nodeRepository.nodeDBbyNum, nodeRepository.ourNodeInfo) { db, our ->
                db.values
                    .filter { it.num != our?.num }
                    .sortedBy { it.user.long_name.ifBlank { it.user.short_name } }
            }
            .stateInWhileSubscribed(initialValue = emptyList())

    private val isConnected =
        radioController.connectionState
            .map { it is ConnectionState.Connected }
            .stateInWhileSubscribed(initialValue = false)

    private val emittedAlerts =
        alertHistoryStore.alerts.stateInWhileSubscribed(initialValue = emptyList())

    val uiState: StateFlow<BipperAlertSendUiState> =
        combine(
                combine(formState, alerteChannelIndex, peerNodes, isConnected, emittedAlerts) {
                        form,
                        alerteIdx,
                        peers,
                        connected,
                        alerts,
                    ->
                        form.copy(
                            alerteChannelIndex = alerteIdx,
                            peerNodes = peers,
                            isConnected = connected,
                            emittedAlerts = alerts,
                        )
                    },
                acksState,
            ) { form, acks ->
                form.copy(acks = acks)
            }
            .stateInWhileSubscribed(initialValue = BipperAlertSendUiState())

    init {
        viewModelScope.launch { watchIncomingAcks() }
    }

    fun setSelectedTab(tab: BipperAlertManageTab) {
        formState.update { it.copy(selectedTab = tab) }
    }

    fun setKind(value: PagerAlertKind) {
        formState.update { it.copy(kind = value) }
    }

    fun setAlertIdText(value: String) {
        formState.update { it.copy(alertIdText = value.filter { ch -> ch.isDigit() }.take(10)) }
    }

    fun setText(value: String) {
        formState.update { it.copy(text = value) }
    }

    fun setAffiliation(value: String) {
        formState.update { it.copy(affiliation = value) }
    }

    fun setDestMode(value: BipperDestMode) {
        formState.update { it.copy(destMode = value) }
    }

    fun setDirectNodeNum(value: Int?) {
        formState.update { it.copy(directNodeNum = value) }
    }

    fun send() {
        safeLaunch(tag = "bipperSendAlert") {
            val state = uiState.value
            if (!state.isConnected) {
                snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_toast_not_connected))
                return@safeLaunch
            }
            if (state.kind != PagerAlertKind.FIN && state.text.isBlank()) {
                snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_send_need_text))
                return@safeLaunch
            }

            val contactKey =
                when (state.destMode) {
                    BipperDestMode.ALERTE_CHANNEL -> {
                        val index = state.alerteChannelIndex
                        if (index == null) {
                            snackbarManager.showSnackbar(
                                message = resolveString(Res.string.bipper_send_no_alerte_channel),
                            )
                            return@safeLaunch
                        }
                        ContactKey.broadcast(index).value
                    }
                    BipperDestMode.DIRECT -> {
                        val num = state.directNodeNum
                        if (num == null) {
                            snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_send_need_node))
                            return@safeLaunch
                        }
                        NodeAddress.ByNum(num).toContactKey(channel = 0).value
                    }
                }

            formState.update { it.copy(busy = true) }
            try {
                val wire = state.preview
                sendMessageUseCase(wire, contactKey)
                recordEmission(state, wire)
                snackbarManager.showSnackbar(
                    message = "${resolveString(Res.string.bipper_send_sent)}: $wire",
                )
            } finally {
                formState.update { it.copy(busy = false) }
            }
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun recordEmission(state: BipperAlertSendUiState, wire: String) {
        val alertId = state.alertIdText.trim().toUIntOrNull()?.takeIf { it > 0u }
        if (state.kind == PagerAlertKind.FIN) {
            alertHistoryStore.markClosed(alertId)
            return
        }
        alertHistoryStore.upsert(
            EmittedAlertRecord(
                id = Uuid.random().toString(),
                kind = state.kind.wire,
                alertId = alertId,
                wire = wire,
                status = EmittedAlertStatus.ACTIVE.name,
                sentAtMs = nowSeconds * 1000,
            ),
        )
    }

    private suspend fun watchIncomingAcks() {
        // Includes filtered rows (hidden from Fr_BlaBla / chats) so Gestion des alertes stays live.
        packetRepository.getPagerAckPackets(limit = 120).collect { packets ->
            val myId = nodeRepository.ourNodeInfo.value?.user?.id
            val rows =
                packets.mapNotNull { packet ->
                    val from = packet.from ?: return@mapNotNull null
                    if (from == NodeAddress.ID_LOCAL || (myId != null && from == myId)) {
                        return@mapNotNull null
                    }
                    val text = packet.text ?: return@mapNotNull null
                    val ack = parsePagerAck(text) ?: return@mapNotNull null
                    val node = nodeRepository.getNode(from)
                    BipperAckRow(
                        packetId = packet.id,
                        fromNodeNum = node.num,
                        fromName =
                        node.user.long_name.ifBlank { node.user.short_name }.ifBlank {
                            "!${node.num.toString(16)}"
                        },
                        ack = ack,
                        receivedTimeMs = packet.time,
                    )
                }
            acksState.value = rows.distinctBy { it.packetId }.sortedByDescending { it.receivedTimeMs }
        }
    }

    private suspend fun resolveString(res: org.jetbrains.compose.resources.StringResource): String =
        org.jetbrains.compose.resources.getString(res)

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
