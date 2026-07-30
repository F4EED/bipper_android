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

const val SERVICE_TAG_SLOT_COUNT = 10

/** T1–T10 membership values stored on a Gaulix bipper. */
data class ServiceTagValues(private val values: Map<Int, String> = emptyMap()) {
    operator fun get(tag: Int): String = values[tag].orEmpty()

    fun withTag(tag: Int, value: String): ServiceTagValues {
        if (tag !in 1..SERVICE_TAG_SLOT_COUNT) {
            return this
        }
        val next = values.toMutableMap()
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            next.remove(tag)
        } else {
            next[tag] = trimmed
        }
        return copy(values = next)
    }

    fun asMap(): Map<Int, String> = values
}

val EMPTY_SERVICE_TAG_VALUES = ServiceTagValues()

/** Parse `#status` tag field: `Tag: T1=SDIS42,T3=Ricamarie,T10=x` or `Tag: aucun` */
fun parseServiceTagValues(tagLine: String): ServiceTagValues {
    var values = EMPTY_SERVICE_TAG_VALUES
    val normalized = tagLine.trim()
    if (normalized.isEmpty() || normalized.contains("aucun", ignoreCase = true)) {
        return values
    }

    val body = normalized.replace(Regex("^tag\\s*:\\s*", RegexOption.IGNORE_CASE), "")
    for (part in body.split(",")) {
        val trimmed = part.trim()
        val eq = Regex("^T(10|[1-9])=(.*)$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
        if (eq != null) {
            values = values.withTag(eq.groupValues[1].toInt(), eq.groupValues[2].trim())
            continue
        }
        val legacy = Regex("^T(10|[1-9])\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
        if (legacy != null) {
            values = values.withTag(legacy.groupValues[1].toInt(), legacy.groupValues[2].trim())
        }
    }
    return values
}

fun formatTagValueCommand(tag: Int, value: String): String {
    val trimmed = value.trim()
    if (tag !in 1..SERVICE_TAG_SLOT_COUNT) {
        return ""
    }
    return if (trimmed.isEmpty()) "#tagval $tag" else "#tagval $tag $trimmed"
}

/** Single flash write: `#tagset T1=foo,…,T10=` */
fun formatTagSetCommand(values: ServiceTagValues): String {
    val parts = (1..SERVICE_TAG_SLOT_COUNT).map { tag -> "T$tag=${values[tag].trim()}" }
    return "#tagset ${parts.joinToString(",")}"
}

fun formatServiceTagValuesLabel(values: ServiceTagValues): String {
    val parts =
        (1..SERVICE_TAG_SLOT_COUNT).filter { values[it].isNotEmpty() }.map { "T$it=${values[it]}" }
    return if (parts.isNotEmpty()) parts.joinToString(",") else "aucun"
}

/** Extract tag segment from `Pager Gaulix… | Tag: …` or `Pager OK — Tag: …` */
fun extractTagLineFromPagerReply(text: String): String? {
    val match = Regex("Tag:\\s*(.+)$", RegexOption.IGNORE_CASE).find(text)
    return match?.groupValues?.get(1)?.trim()
}
