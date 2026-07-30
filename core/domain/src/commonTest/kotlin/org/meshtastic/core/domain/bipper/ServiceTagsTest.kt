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

import kotlin.test.Test
import kotlin.test.assertEquals

class ServiceTagsTest {
    @Test
    fun parseTenSlots() {
        val values = parseServiceTagValues("T1=SDIS42,T3=Ricamarie,T10=udio")
        assertEquals("SDIS42", values[1])
        assertEquals("Ricamarie", values[3])
        assertEquals("udio", values[10])
        assertEquals("", values[2])
    }

    @Test
    fun formatTagSetIncludesAllSlots() {
        val values = EMPTY_SERVICE_TAG_VALUES.withTag(1, "SDIS42").withTag(10, "x")
        assertEquals(
            "#tagset T1=SDIS42,T2=,T3=,T4=,T5=,T6=,T7=,T8=,T9=,T10=x",
            formatTagSetCommand(values),
        )
    }

    @Test
    fun formatLabelOmitsEmpty() {
        val values = EMPTY_SERVICE_TAG_VALUES.withTag(2, "test")
        assertEquals("T2=test", formatServiceTagValuesLabel(values))
    }
}
