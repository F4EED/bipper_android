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
import org.meshtastic.core.repository.usecase.SendMessageUseCase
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
    STATUS,
}

enum class BipperReportKind {
    WAYPOINT,
    STATUS,
}

data class BipperReportType(
    val id: String,
    val label: String,
    val emoji: String,
    val iconCodepoint: Int,
    val kind: BipperReportKind,
    val categories: Set<BipperReportCategory>,
) {
    companion object {
        private val STATUS_SHARED =
            listOf(
                status("parti", "PARTI", "🚶", 0x1F6B6),
                status("sur_les_lieux", "SUR LES LIEUX", "📍", 0x1F4CD),
                status("alerte_recue", "Alerte bien reçus et lu", "✅", 0x2705),
                status("depart_hopital", "DEPART HOPITAL", "🚑", 0x1F691),
                status("arrivee_hopital", "ARRIVEE HOPITAL", "🏥", 0x1F3E5),
                status("disponible", "DISPONIBLE", "🟢", 0x2705),
                status("indisponible", "INDISPONIBLE", "🔴", 0x1F534),
                status("rentre", "RENTRE", "🏠", 0x1F3E0),
                status("police_ssl", "POLICE SSL", "👮", 0x1F46E),
                status("gendarmerie_ssl", "GENDARMERIE SSL", "🏛️", 0x1F3DB),
                status("smur_ssl", "SMUR SSL", "🚑", 0x1F691),
                status("gdf_ssl", "GDF SSL", "⛽", 0x26FD),
                status("cg_ssl", "CG SSL", "🏗️", 0x1F3D7),
                status("dir_ssl", "DIR SSL", "🛣️", 0x1F6E3),
                status("dispo_hors_secteur", "DISPO HORS SECTEUR", "📡", 0x1F4E1),
                status("pol_municipal_ssl", "POL. Municipal SSL", "🚨", 0x1F6A8),
                status("brig_ssl", "BRIG. SSL", "🌿", 0x1F33F),
                status("maire_ssl", "MAIRE SSL", "🏛️", 0x1F3DB),
            )

        val ALL: List<BipperReportType> =
            listOf(
                waypoint("axe_inonde", "Axe inondé", "🌊", 0x1F30A, setOf(BipperReportCategory.ROUTES)),
                waypoint("axe_barree", "Axe barré", "🚫", 0x1F6AB, setOf(BipperReportCategory.ROUTES)),
                waypoint("objet_sur_axe", "Objet sur axe", "📦", 0x1F4E6, setOf(BipperReportCategory.ROUTES)),
                waypoint("arbre_sur_axe", "Arbre sur axe", "🌳", 0x1F333, setOf(BipperReportCategory.ROUTES)),
                waypoint("accident_routier", "Accident routier", "🚨", 0x1F6A8, setOf(BipperReportCategory.ROUTES)),
                waypoint("incendie", "Incendie", "🔥", 0x1F525, setOf(BipperReportCategory.CRISES)),
                waypoint("inondation", "Inondation", "🌊", 0x1F30A, setOf(BipperReportCategory.CRISES)),
            ) +
                STATUS_SHARED +
                listOf(
                    status(
                        "rele_sar",
                        "RELE. SAR",
                        "🛟",
                        0x1F6DF,
                        setOf(BipperReportCategory.CRISES),
                    ),
                )

        fun forCategory(category: BipperReportCategory): List<BipperReportType> =
            ALL.filter { category in it.categories }

        private fun waypoint(
            id: String,
            label: String,
            emoji: String,
            icon: Int,
            categories: Set<BipperReportCategory>,
        ) = BipperReportType(id, label, emoji, icon, BipperReportKind.WAYPOINT, categories)

        private fun status(
            id: String,
            label: String,
            emoji: String,
            icon: Int,
            categories: Set<BipperReportCategory> =
                setOf(
                    BipperReportCategory.CRISES,
                    BipperReportCategory.SECOURISTES,
                    BipperReportCategory.STATUS,
                ),
        ) = BipperReportType(id, label, emoji, icon, BipperReportKind.STATUS, categories)
    }
}

data class BipperReportUiState(
    val category: BipperReportCategory = BipperReportCategory.ROUTES,
    val type: BipperReportType = BipperReportType.forCategory(BipperReportCategory.ROUTES).first(),
    val radioHasPosition: Boolean = false,
    val terminalHasPosition: Boolean = false,
    val baliseChannelIndex: Int? = null,
    val alerteChannelIndex: Int? = null,
    val isConnected: Boolean = false,
    val busy: Boolean = false,
) {
    val canSendPosition: Boolean
        get() = radioHasPosition || terminalHasPosition

    val typesInCategory: List<BipperReportType>
        get() = BipperReportType.forCategory(category)

    val canSend: Boolean
        get() =
            isConnected &&
                !busy &&
                typesInCategory.isNotEmpty() &&
                (type.kind == BipperReportKind.STATUS || canSendPosition)
}

@KoinViewModel
class BipperReportViewModel(
    private val nodeRepository: NodeRepository,
    private val radioConfigRepository: RadioConfigRepository,
    private val radioController: RadioController,
    private val locationService: LocationService,
    private val sendMessageUseCase: SendMessageUseCase,
    private val snackbarManager: SnackbarManager,
) : ViewModel() {
    private val formState = MutableStateFlow(BipperReportUiState())
    private val terminalHasPosition = MutableStateFlow(false)

    private val channelIndexes =
        radioConfigRepository.channelSetFlow
            .map { set -> findBaliseChannelIndex(set) to findAlerteChannelIndex(set) }
            .stateInWhileSubscribed(initialValue = null to null)

    private val radioHasPosition =
        nodeRepository.ourNodeInfo
            .map { it?.validPosition != null }
            .stateInWhileSubscribed(initialValue = false)

    private val isConnected =
        radioController.connectionState
            .map { it is ConnectionState.Connected }
            .stateInWhileSubscribed(initialValue = false)

    val uiState: StateFlow<BipperReportUiState> =
        combine(formState, channelIndexes, radioHasPosition, isConnected, terminalHasPosition) {
                form,
                channels,
                hasRadioPos,
                connected,
                hasTerminalPos,
            ->
                form.copy(
                    baliseChannelIndex = channels.first,
                    alerteChannelIndex = channels.second,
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
                    types.any { it.id == state.type.id } -> types.first { it.id == state.type.id }
                    else -> types.first()
                }
            state.copy(category = value, type = nextType)
        }
    }

    fun setType(value: BipperReportType) {
        formState.update { it.copy(type = value) }
    }

    fun send() {
        safeLaunch(tag = "bipperSendReport") {
            val state = uiState.value
            if (!state.isConnected) {
                snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_toast_not_connected))
                return@safeLaunch
            }

            formState.update { it.copy(busy = true) }
            try {
                when (state.type.kind) {
                    BipperReportKind.STATUS -> sendStatus(state)
                    BipperReportKind.WAYPOINT -> sendWaypoint(state)
                }
            } finally {
                formState.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun sendStatus(state: BipperReportUiState) {
        val channelIndex = state.alerteChannelIndex ?: 0
        val contactKey = ContactKey.broadcast(channelIndex).value
        sendMessageUseCase(state.type.label, contactKey)
        snackbarManager.showSnackbar(message = "${resolveString(Res.string.bipper_report_sent)}: ${state.type.label}")
    }

    private suspend fun sendWaypoint(state: BipperReportUiState) {
        val resolved = resolvePosition()
        if (resolved == null) {
            snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_report_need_position))
            return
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
        val contactKey = ContactKey.broadcast(channelIndex).value
        val parsedKey = ContactKey(contactKey)
        val packet = DataPacket(parsedKey.addressString, parsedKey.channel, waypoint)
        if (waypoint.id != 0) {
            radioController.sendMessage(packet)
        }
        snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_report_sent))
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
