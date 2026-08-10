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
package org.meshtastic.core.domain.bipper

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Wire kinds for Gaulix pager text commands (`#alerte`, `#secours`, …). */
enum class PagerAlertKind(val wire: String) {
    ALERTE("alerte"),
    SECOURS("secours"),
    VIGILANCE("vigilance"),
    INFO("info"),
    FIN("fin"),
}

/**
 * @param alertId optional alert number (firmware v1.11+)
 * @param affiliations entity tags matched against T1–T10 (OR). Empty = all bippers.
 * @param affiliation legacy single tag; used if [affiliations] is empty.
 */
data class PagerAlertPayload(
    val kind: PagerAlertKind,
    val alertId: UInt? = null,
    val text: String = "",
    val affiliations: List<String> = emptyList(),
    val affiliation: String = "",
)

/** Parse free-text affiliation field: `SDIS42, test #DEPT42` → list */
fun parseAffiliationInput(raw: String): List<String> =
    raw
        .split(Regex("[\\s,;]+"))
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotEmpty() }

private fun PagerAlertPayload.normalizedAffiliations(): List<String> {
    val fromList =
        affiliations.map { it.trim().removePrefix("#").replace(Regex("\\s+"), "") }.filter { it.isNotEmpty() }
    if (fromList.isNotEmpty()) {
        return fromList
    }
    val single = affiliation.trim().removePrefix("#").replace(Regex("\\s+"), "")
    return if (single.isNotEmpty()) listOf(single) else emptyList()
}

/** Build wire text: `#alerte [N] <texte> [#entité…]` */
fun formatPagerAlertCommand(payload: PagerAlertPayload): String {
    val text = payload.text.trim().replace(Regex("\\s+"), " ")
    val affiliations = payload.normalizedAffiliations()
    val alertId = payload.alertId?.takeIf { it > 0u }

    if (payload.kind == PagerAlertKind.FIN) {
        val parts = mutableListOf("#fin")
        if (alertId != null) {
            parts.add(alertId.toString())
        }
        affiliations.forEach { parts.add("#$it") }
        return parts.joinToString(" ")
    }

    val parts = mutableListOf("#${payload.kind.wire}")
    if (alertId != null) {
        parts.add(alertId.toString())
    }
    if (text.isNotEmpty()) {
        parts.add(text)
    }
    affiliations.forEach { parts.add("#$it") }
    return parts.joinToString(" ")
}

fun parsePagerAlertCommand(raw: String): PagerAlertPayload? {
    val trimmed = raw.trim().replace(Regex("\\s+"), " ")
    val match =
        Regex("^#(alerte|secours|vigilance|info|fin)(?:\\s+(.*))?$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
            ?: return null
    val kindWire = match.groupValues[1].lowercase()
    val kind = PagerAlertKind.entries.first { it.wire == kindWire }
    val rest = match.groupValues.getOrElse(2) { "" }.trim()
    if (rest.isEmpty()) {
        return PagerAlertPayload(kind = kind)
    }

    val tokens = rest.split(" ").toMutableList()
    var alertId: UInt? = null
    if (tokens.isNotEmpty() && tokens[0].all { it.isDigit() }) {
        alertId = tokens.removeAt(0).toUIntOrNull()
    }

    val affiliations = mutableListOf<String>()
    while (tokens.isNotEmpty()) {
        val last = tokens.last()
        if (last.startsWith("#") && last.length > 1) {
            affiliations.add(0, last.removePrefix("#"))
            tokens.removeAt(tokens.lastIndex)
        } else {
            break
        }
    }

    return PagerAlertPayload(
        kind = kind,
        alertId = alertId,
        text = tokens.joinToString(" ").trim(),
        affiliations = affiliations,
        affiliation = affiliations.firstOrNull().orEmpty(),
    )
}

/**
 * Parsed bipper read-ACK (firmware v1.12+).
 *
 * Wire: `Pager ACK alerte [#N] JJ/MM HH:MM[ — text][ | latN/S lonE/W]`
 */
data class PagerAck(
    val alertId: UInt? = null,
    val timeLabel: String,
    val text: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val raw: String = "",
)

private val PAGER_ACK_REGEX =
    Regex(
        """^Pager ACK alerte(?: #(\d+))? (\d{2}/\d{2} \d{2}:\d{2})(?: — (.+?))?(?: \| ([\d.]+)([NSns]) ([\d.]+)([EWew]))?$""",
        RegexOption.IGNORE_CASE,
    )

/** Parse a pager read-ACK DM. Returns null if [raw] is not an ACK. */
fun parsePagerAck(raw: String): PagerAck? {
    val trimmed = raw.trim().replace(Regex("\\s+"), " ")
    val match = PAGER_ACK_REGEX.matchEntire(trimmed) ?: return null
    val alertId = match.groupValues[1].takeIf { it.isNotEmpty() }?.toUIntOrNull()
    val timeLabel = match.groupValues[2]
    val text = match.groupValues[3].trim()
    val latAbs = match.groupValues[4].takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    val latHem = match.groupValues[5]
    val lonAbs = match.groupValues[6].takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    val lonHem = match.groupValues[7]
    val latitude =
        if (latAbs != null && latHem.isNotEmpty()) {
            if (latHem.equals("S", ignoreCase = true)) -latAbs else latAbs
        } else {
            null
        }
    val longitude =
        if (lonAbs != null && lonHem.isNotEmpty()) {
            if (lonHem.equals("W", ignoreCase = true)) -lonAbs else lonAbs
        } else {
            null
        }
    return PagerAck(
        alertId = alertId,
        timeLabel = timeLabel,
        text = text,
        latitude = latitude,
        longitude = longitude,
        raw = trimmed,
    )
}

/** JJ/MM HH:MM label for [formatPagerAck], using the device local timezone by default. */
fun formatPagerAckTimeLabel(
    instant: Instant = Clock.System.now(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): String {
    val dt = instant.toLocalDateTime(timeZone)
    val day = dt.dayOfMonth.toString().padStart(2, '0')
    val month = dt.monthNumber.toString().padStart(2, '0')
    val hour = dt.hour.toString().padStart(2, '0')
    val minute = dt.minute.toString().padStart(2, '0')
    return "$day/$month $hour:$minute"
}

/**
 * Build wire text for a phone / bipper read-ACK.
 *
 * Wire: `Pager ACK alerte [#N] JJ/MM HH:MM[ — text][ | latN/S lonE/W]`
 */
fun formatPagerAck(
    alertId: UInt? = null,
    timeLabel: String = formatPagerAckTimeLabel(),
    text: String = "",
    latitude: Double? = null,
    longitude: Double? = null,
): String {
    val parts = mutableListOf("Pager ACK alerte")
    alertId?.takeIf { it > 0u }?.let { parts.add("#$it") }
    parts.add(timeLabel)
    val cleaned = text.trim().replace(Regex("\\s+"), " ")
    var wire = parts.joinToString(" ")
    if (cleaned.isNotEmpty()) {
        wire += " — $cleaned"
    }
    if (latitude != null && longitude != null) {
        val latHem = if (latitude < 0) "S" else "N"
        val lonHem = if (longitude < 0) "W" else "E"
        wire += " | ${formatPagerAckCoord(kotlin.math.abs(latitude))}$latHem " +
            "${formatPagerAckCoord(kotlin.math.abs(longitude))}$lonHem"
    }
    return wire
}

/** Fixed 5-decimal coord fragment without locale decimal separators. */
internal fun formatPagerAckCoord(value: Double): String {
    val scaled = (value * 100_000.0 + 0.5).toLong().coerceAtLeast(0L)
    val intPart = scaled / 100_000L
    val frac = (scaled % 100_000L).toString().padStart(5, '0')
    return "$intPart.$frac"
}
