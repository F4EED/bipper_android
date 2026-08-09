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
import kotlinx.coroutines.delay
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
import org.meshtastic.core.resources.bipper_send_no_alerte_channel
import org.meshtastic.core.resources.bipper_toast_not_connected
import org.meshtastic.core.ui.util.SnackbarManager
import org.meshtastic.core.ui.viewmodel.safeLaunch
import org.meshtastic.core.ui.viewmodel.stateInWhileSubscribed
import org.meshtastic.proto.ChannelSet
import org.meshtastic.proto.MeshPacket
import org.meshtastic.proto.Waypoint

enum class BipperReportCategory {
    ROUTES,
    STATUS,
    SDIS,
    SECOURISME,
    CRISE,
    ADRASEC,
    METEO,
}

data class BipperReportType(
    val id: String,
    val label: String,
    val emoji: String,
    val iconCodepoint: Int,
    val categories: Set<BipperReportCategory>,
) {
    companion object {
        private val R = BipperReportCategory.ROUTES
        private val C = BipperReportCategory.CRISE
        private val S = BipperReportCategory.SECOURISME
        private val T = BipperReportCategory.STATUS
        private val A = BipperReportCategory.ADRASEC
        private val D = BipperReportCategory.SDIS
        private val M = BipperReportCategory.METEO

        /** Aligned with web reportTypes.ts / Signalement GerMaCrise_v1.xlsx */
        val ALL: List<BipperReportType> =
            listOf(
                type("axe_inonde", "Axe inondé", "🌊", 0x1F30A, R, C, S, A, D),
                type("axe_barre", "Axe barré", "🚫", 0x1F6AB, R, C, S, A, D),
                type("objet_sur_axe", "Objet sur axe", "📦", 0x1F4E6, R, C, S, A, D),
                type("arbre_sur_axe", "Arbre sur axe", "🌳", 0x1F333, R, C, S, A, D),
                type("animal_sur_axe", "Animal sur axe", "🦌", 0x1F98C, R, C, A, D),
                type("accident_sur_axe", "Accident sur axe", "🚨", 0x1F6A8, R, C, S, A, D),
                type("incendie", "Incendie", "🔥", 0x1F525, R, C, S, A, D),
                type("inondation", "Inondation", "🌊", 0x1F30A, R, C, S, A, D),
                type("parti", "PARTI", "🚶", 0x1F6B6, T, D),
                type("sur_les_lieux", "SUR LES LIEUX", "📍", 0x1F4CD, T, D),
                type("alerte_recue", "Alerte bien reçus et lu", "✅", 0x2705, R, C, S, T, A, D),
                type("depart_hopital", "DEPART HOPITAL", "🚑", 0x1F691, C, S, T, D),
                type("arrivee_hopital", "ARRIVEE HOPITAL", "🏥", 0x1F3E5, C, S, T, D),
                type("disponible", "DISPONIBLE", "🟢", 0x1F7E2, T, D),
                type("indisponible", "INDISPONIBLE", "🔴", 0x1F534, T, D),
                type("rentre", "RENTRE", "🏠", 0x1F3E0, T, D),
                type("police_ssl", "POLICE SSL", "👮", 0x1F46E, T, D),
                type("gendarmerie_ssl", "GENDARMERIE SSL", "🏛️", 0x1F3DB, T, D),
                type("smur_ssl", "SMUR SSL", "🚑", 0x1F691, T, D),
                type("gdf_ssl", "GDF SSL", "⛽", 0x26FD, T, D),
                type("cg_ssl", "CG SSL", "🏗️", 0x1F3D7, T, D),
                type("dtt_ssl", "DTT SSL", "📋", 0x1F4CB, T, D),
                type("dir_ssl", "DIR SSL", "🛣️", 0x1F6E3, T, D),
                type("brig_verte_ssl", "Brig. Verte SSL", "🌿", 0x1F33F, T, D),
                type("pol_muni_ssl", "Pol. Muni. SSL", "🚨", 0x1F6A8, T, D),
                type("mairie_ssl", "Mairie SSL", "🏛️", 0x1F3DB, T, D),
                type("releve_sar", "Relève SAR", "🛟", 0x1F6DF, T, D),
                type("dispo_hors_secteur", "Dispo hors secteur", "📡", 0x1F4E1, T, D),
                type("cai_chu", "CAI/CHU", "🏥", 0x1F3E5, C, S),
                type("equipes_secouriste", "Équipes secouriste", "🚑", 0x1F691, C, S),
                type("releve_sater_sans_signal", "Relevé SATER (sans signal)", "📡", 0x1F4E1, C, A),
                type("releve_sater_avec_signal", "Relevé SATER (avec signal)", "📶", 0x1F4F6, C, A),
                type("point_sar", "Point SAR", "🛟", 0x1F6DF, C, S, A, D),
                // Secourisme — lot terrain
                type("poste_secours", "Poste secours", "🏥", 0x1F3E5, S),
                type("pma", "PMA", "🚑", 0x1F691, S, C),
                type("dps", "DPS", "📋", 0x1F4CB, S),
                type("zone_triage", "Zone triage", "🏷️", 0x1F3F7, S, C),
                type("zav", "ZAV", "📍", 0x1F4CD, S),
                type("victimes", "Victime(s)", "🚶", 0x1F6B6, S),
                type("blesse_leger", "Blessé léger", "🩹", 0x1FA79, S),
                type("blesse_grave", "Blessé grave", "🩸", 0x1FA78, S),
                type("demande_renfort", "Demande renfort", "📢", 0x1F4E2, S, C),
                type("fin_intervention", "Fin d'intervention", "✅", 0x2705, S),
                // Météo — conditions du moment
                type("pluie", "Pluie", "🌧️", 0x1F327, M),
                type("pluie_forte", "Pluie forte", "💧", 0x1F4A7, M),
                type("orage", "Orage", "⛈️", 0x26C8, M),
                type("fort_orage", "Fort orage", "⚡", 0x26A1, M),
                type("brouillard", "Brouillard", "🌫️", 0x1F32B, M),
                type("neige", "Neige", "❄️", 0x2744, M),
                type("grele", "Grêle", "🧊", 0x1F9CA, M),
                type("vent_fort", "Vent fort", "💨", 0x1F4A8, M),
                type("canicule", "Canicule", "🥵", 0x1F975, M),
                type("gel", "Gel", "🥶", 0x1F976, M),
                type("verglas", "Verglas", "⚠️", 0x26A0, M),
            )

        fun forCategory(category: BipperReportCategory): List<BipperReportType> =
            ALL.filter { category in it.categories }

        private fun type(
            id: String,
            label: String,
            emoji: String,
            icon: Int,
            vararg categories: BipperReportCategory,
        ) = BipperReportType(id, label, emoji, icon, categories.toSet())
    }
}

data class BipperReportUiState(
    val category: BipperReportCategory = BipperReportCategory.ROUTES,
    val type: BipperReportType = BipperReportType.forCategory(BipperReportCategory.ROUTES).first(),
    val radioHasPosition: Boolean = false,
    val terminalHasPosition: Boolean = false,
    val alerteChannelIndex: Int? = null,
    val baliseChannelIndex: Int? = null,
    val isConnected: Boolean = false,
    val busy: Boolean = false,
) {
    val canSendPosition: Boolean
        get() = radioHasPosition || terminalHasPosition

    val typesInCategory: List<BipperReportType>
        get() = BipperReportType.forCategory(category)

    /** Button enabled when connected; GPS is resolved at send (hardware then phone). */
    val canSend: Boolean
        get() = isConnected && !busy && typesInCategory.isNotEmpty()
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

    private val channelIndexes =
        radioConfigRepository.channelSetFlow
            .map { findAlerteChannelIndex(it) to findBaliseChannelIndex(it) }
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
                    alerteChannelIndex = channels.first,
                    baliseChannelIndex = channels.second,
                    radioHasPosition = hasRadioPos,
                    terminalHasPosition = hasTerminalPos,
                    isConnected = connected,
                )
            }
            .stateInWhileSubscribed(initialValue = BipperReportUiState())

    init {
        viewModelScope.launch { refreshTerminalPosition() }
        viewModelScope.launch {
            // Keep phone GPS probed as fallback when hardware GPS is absent.
            radioHasPosition.collect { hasRadio ->
                if (!hasRadio) refreshTerminalPosition()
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
                sendWaypoint(state)
            } finally {
                formState.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun sendWaypoint(state: BipperReportUiState) {
        val resolved = resolvePosition()
        if (resolved == null) {
            snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_report_need_position))
            return
        }
        // Dual TX WAYPOINT_APP: Fr_Balise (carte / mesh) puis Alerte (pager / MQTT).
        val alerteCh = state.alerteChannelIndex
        if (alerteCh == null) {
            snackbarManager.showSnackbar(message = resolveString(Res.string.bipper_send_no_alerte_channel))
            return
        }
        val baliseCh = state.baliseChannelIndex ?: 0
        val name = "${state.type.emoji} ${state.type.label}".take(30)
        val description = "${state.type.label} (${resolved.sourceLabel})"
        val waypointId = radioController.generatePacketId()
        if (waypointId == 0) return
        val waypoint =
            Waypoint(
                id = waypointId,
                latitude_i = resolved.latI,
                longitude_i = resolved.lonI,
                name = name,
                description = description,
                icon = state.type.iconCodepoint,
                expire = 0, // never (protobuf convention; avoids ms/sec mixups on receivers)
            )
        // Fr_Balise d'abord. wantAck=false : un broadcast wantAck peut saturer la file radio
        // et faire perdre le 2e paquet (symptôme : MQTT/ami ne voit que Alerte).
        val channelsToSend = listOf(baliseCh, alerteCh).distinct()
        for ((i, channelIndex) in channelsToSend.withIndex()) {
            val contactKey = ContactKey.broadcast(channelIndex).value
            val parsedKey = ContactKey(contactKey)
            val packet =
                DataPacket(parsedKey.addressString, parsedKey.channel, waypoint).apply {
                    id = radioController.generatePacketId()
                    wantAck = false
                    priority = MeshPacket.Priority.ALERT.value
                }
            radioController.sendMessage(packet)
            if (i < channelsToSend.lastIndex) {
                delay(DUAL_TX_GAP_MS)
            }
        }
        snackbarManager.showSnackbar(
            message =
            "${resolveString(Res.string.bipper_report_sent)} · Fr_Balise ch$baliseCh + Alerte ch$alerteCh",
        )
    }

    private data class ResolvedPosition(val latI: Int, val lonI: Int, val sourceLabel: String)

    /**
     * GPS order: (1) hardware / radio node, (2) smartphone. Returns null if neither is usable —
     * caller must not send.
     */
    private suspend fun resolvePosition(): ResolvedPosition? {
        val radio = nodeRepository.ourNodeInfo.value?.validPosition
        if (radio != null) {
            val latI = radio.latitude_i ?: 0
            val lonI = radio.longitude_i ?: 0
            if (latI != 0 && lonI != 0) {
                return ResolvedPosition(latI, lonI, "GPS hardware")
            }
        }

        val latLon = locationService.getCurrentLocation().toLatLonOrNull()
        if (latLon != null) {
            terminalHasPosition.value = true
            return ResolvedPosition(
                (latLon.first * 1e7).toInt(),
                (latLon.second * 1e7).toInt(),
                "GPS smartphone",
            )
        }
        terminalHasPosition.value = false
        return null
    }

    private suspend fun refreshTerminalPosition() {
        terminalHasPosition.value = locationService.getCurrentLocation().toLatLonOrNull() != null
    }

    private suspend fun resolveString(res: org.jetbrains.compose.resources.StringResource): String =
        org.jetbrains.compose.resources.getString(res)

    companion object {
        /** Pause between the two LoRa TX so the radio queue can flush. */
        private const val DUAL_TX_GAP_MS = 500L

        fun findAlerteChannelIndex(channelSet: ChannelSet): Int? {
            for (index in channelSet.settings.indices) {
                val name = channelSet.getChannel(index)?.name ?: channelSet.settings[index].name
                if (name.equals("Alerte", ignoreCase = true)) {
                    return index
                }
            }
            return null
        }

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
