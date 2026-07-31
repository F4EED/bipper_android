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

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single
import org.meshtastic.core.domain.bipper.PagerAlertKind

enum class EmittedAlertStatus {
    ACTIVE,
    CLOSED,
}

@Serializable
data class EmittedAlertRecord(
    val id: String,
    val kind: String,
    val alertId: UInt? = null,
    val wire: String,
    val status: String,
    val sentAtMs: Long,
)

@Single
class BipperAlertHistoryStore(
    @Named("AppDataStore") private val dataStore: DataStore<Preferences>,
) {
    private val json = Json { ignoreUnknownKeys = true }

    val alerts: Flow<List<EmittedAlertRecord>> =
        dataStore.data.map { prefs ->
            val raw = prefs[KEY_ALERTS].orEmpty()
            if (raw.isBlank()) {
                emptyList()
            } else {
                runCatching { json.decodeFromString<List<EmittedAlertRecord>>(raw) }.getOrDefault(emptyList())
            }
        }

    suspend fun upsert(record: EmittedAlertRecord) {
        dataStore.edit { prefs ->
            val current = decode(prefs[KEY_ALERTS])
            val next =
                buildList {
                    add(record)
                    current.filterNot { it.id == record.id }.forEach { add(it) }
                }
                    .take(MAX_ALERTS)
            prefs[KEY_ALERTS] = json.encodeToString(next)
        }
    }

    suspend fun markClosed(alertId: UInt?) {
        dataStore.edit { prefs ->
            val current = decode(prefs[KEY_ALERTS])
            val next =
                current.map { record ->
                    val matches =
                        when {
                            alertId != null && alertId > 0u -> record.alertId == alertId
                            alertId == null || alertId == 0u ->
                                record.status == EmittedAlertStatus.ACTIVE.name &&
                                    record.kind != PagerAlertKind.FIN.wire
                            else -> false
                        }
                    if (matches) record.copy(status = EmittedAlertStatus.CLOSED.name) else record
                }
            prefs[KEY_ALERTS] = json.encodeToString(next)
        }
    }

    private fun decode(raw: String?): List<EmittedAlertRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<EmittedAlertRecord>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private val KEY_ALERTS = stringPreferencesKey("bipper_emitted_alerts_v1")
        private const val MAX_ALERTS = 100
    }
}
