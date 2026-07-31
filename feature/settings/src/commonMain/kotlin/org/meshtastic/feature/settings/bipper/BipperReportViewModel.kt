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
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.ContactKey
import org.meshtastic.core.model.DataPacket
import org.meshtastic.core.model.util.getChannel
import org.meshtastic.core.repository.LocationService
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.RadioConfigRepository
import org.meshtastic.core.repository.RadioController
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_report_need_position
import org.meshtastic.core.resources.bipper_report_sent
import org.meshtastic.core.resources.bipper_toast_not_connected
import org.meshtastic.core.ui.util.SnackbarManager
import org.meshtastic.core.ui.viewmodel.safeLaunch
import org.meshtastic.core.ui.viewmodel.stateInWhileSubscribed
import org.meshtastic.proto.ChannelSet
import org.meshtastic.proto.Waypoint

enum class BipperReportCategory {
    ROUTES,
    CRISES,
    SECOURISTES,
}

enum class BipperReportType(
    val label: String,
    val iconCodepoint: Int,
    val emoji: String,
    val category: BipperReportCategory,
) {
    AXE_INONDE("Axe inondé", 0x1F30A, "🌊", BipperReportCategory.ROUTES),
    AXE_BARREE("Axe barrée", 0x1F6AB, "🚫", BipperReportCategory.ROUTES),
    OBJET_SUR_AXE("Objet sur axe", 0x1F4E6, "📦", BipperReportCategory.ROUTES),
    ACCIDENT("Accident", 0x1F6A8, "🚨", BipperReportCategory.ROUTES),
    INCENDIE("Incendie", 0x1F525, "🔥", BipperReportCategory.CRISES),
    ARBRE_SUR_AXE("Arbre sur axe", 0x1F333, "🌳", BipperReportCategory.CRISES),
    ;

    companion object {
        fun forCategory(category: BipperReportCategory): List<BipperReportType> =
            entries.filter { it.category == category }
    }
}

data class BipperReportUiState(
    val category: BipperReportCategory = BipperReportCategory.ROUTES,
    val type: BipperReportType = BipperReportType.AXE_INONDE,
    val radioHasPosition: Boolean = false,
    val terminalHasPosition: Boolean = false,
    val baliseChannelIndex: Int? = null,
    val isConnected: Boolean = false,
    val busy: Boolean = false,
) {
    val canSendPosition: Boolean
        get() = radioHasPosition || terminalHasPosition

    val typesInCategory: List<BipperReportType>
        get() = BipperReportType.forCategory(category)
}

@KoinViewModel
class BipperReportViewModel(
    private val nodeRepository: NodeRepository,
    private val radioConfigRepository: RadioConfigRepository,
    private val radioController: RadioController,
    private val locationService: LocationService,
    private val snackbarManager: SnackbarManager,
) : ViewModel() {
    private val formState = MutableStateFlow(BipperReportUiState())
    private val terminalHasPosition = MutableStateFlow(false)

    private val baliseChannelIndex =
        radioConfigRepository.channelSetFlow
            .map { findBaliseChannelIndex(it) }
            .stateInWhileSubscribed(initialValue = null)

    private val radioHasPosition =
        nodeRepository.ourNodeInfo
            .map { it?.validPosition != null }
            .stateInWhileSubscribed(initialValue = false)

    private val isConnected =
        radioController.connectionState
            .map { it is ConnectionState.Connected }
            .stateInWhileSubscribed(initialValue = false)

    val uiState: StateFlow<BipperReportUiState> =
        combine(formState, baliseChannelIndex, radioHasPosition, isConnected, terminalHasPosition) {
                form,
                baliseIdx,
                hasRadioPos,
                connected,
                hasTerminalPos,
            ->
                form.copy(
                    baliseChannelIndex = baliseIdx,
                    radioHasPosition = hasRadioPos,
                    terminalHasPosition = hasTerminalPos,
                    isConnected = connected,
                )
            }
            .stateInWhileSubscribed(initialValue = BipperReportUiState())

    init {
        viewModelScope.launch {
            radioHasPosition.collect { hasRadio ->
                if (hasRadio) {
                    terminalHasPosition.value = false
                } else {
                    refreshTerminalPosition()
                }
            }
        }
    }

    fun setCategory(value: BipperReportCategory) {
        formState.update { state ->
            val types = BipperReportType.forCategory(value)
            val nextType =
                when {
                    types.isEmpty() -> state.type
                    state.type.category == value -> state.type
                    else -> types.first()
                }
            state.copy(category = value, type = nextType)
        }
    }

    fun setType(value: BipperReportType) {
        formState.update { it.copy(type = value, category = value.category) }
    }

    fun send() {
        safeLaunch(tag = "bipperSendReport") {
            val state = uiState.value
            if (!state.isConnected) {
                snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_toast_not_connected))
                return@safeLaunch
            }

            val resolved = resolvePosition()
            if (resolved == null) {
                snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_report_need_position))
                return@safeLaunch
            }

            val channelIndex = state.baliseChannelIndex ?: 0
            val name = "${state.type.emoji} ${state.type.label}".take(30)
            val description = "${state.type.label} (${resolved.sourceLabel})"
            val waypoint =
                Waypoint(
                    id = radioController.generatePacketId(),
                    latitude_i = resolved.latI,
                    longitude_i = resolved.lonI,
                    name = name,
                    description = description,
                    icon = state.type.iconCodepoint,
                    expire = Int.MAX_VALUE,
                )

            formState.update { it.copy(busy = true) }
            try {
                val contactKey = ContactKey.broadcast(channelIndex).value
                val parsedKey = ContactKey(contactKey)
                val packet = DataPacket(parsedKey.addressString, parsedKey.channel, waypoint)
                if (waypoint.id != 0) {
                    radioController.sendMessage(packet)
                }
                snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_report_sent))
            } finally {
                formState.update { it.copy(busy = false) }
            }
        }
    }

    private data class ResolvedPosition(val latI: Int, val lonI: Int, val sourceLabel: String)

    private suspend fun resolvePosition(): ResolvedPosition? {
        val pos = nodeRepository.ourNodeInfo.value?.validPosition
        if (pos != null) {
            return ResolvedPosition(pos.latitude_i ?: 0, pos.longitude_i ?: 0, "GPS radio")
        }
        val latLon = locationService.getCurrentLocation().toLatLonOrNull()
        if (latLon != null) {
            terminalHasPosition.value = true
            return ResolvedPosition((latLon.first * 1e7).toInt(), (latLon.second * 1e7).toInt(), "GPS terminal")
        }
        terminalHasPosition.value = false
        return null
    }

    private suspend fun refreshTerminalPosition() {
        val latLon = locationService.getCurrentLocation().toLatLonOrNull()
        terminalHasPosition.value = latLon != null
    }

    private suspend fun resolveString(res: org.jetbrains.compose.resources.StringResource): String =
        org.jetbrains.compose.resources.getString(res)

    companion object {
        fun findBaliseChannelIndex(channelSet: ChannelSet): Int? {
            for (index in channelSet.settings.indices) {
                val name = channelSet.getChannel(index)?.name ?: channelSet.settings[index].name
                if (name.equals("Fr_Balise", ignoreCase = true) || name.equals("FrBalise", ignoreCase = true)) {
                    return index
                }
            }
            return null
        }
    }
}
