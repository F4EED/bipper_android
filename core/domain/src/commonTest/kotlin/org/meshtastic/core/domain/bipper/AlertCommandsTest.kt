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
import kotlin.test.assertNull

class AlertCommandsTest {
    @Test
    fun formatAlerteWithAffiliation() {
        val wire =
            formatPagerAlertCommand(
                PagerAlertPayload(kind = PagerAlertKind.ALERTE, text = "mise en alerte", affiliation = "test"),
            )
        assertEquals("#alerte mise en alerte #test", wire)
    }

    @Test
    fun formatAlerteWithIdAndMultiAffiliations() {
        val wire =
            formatPagerAlertCommand(
                PagerAlertPayload(
                    kind = PagerAlertKind.ALERTE,
                    alertId = 42u,
                    text = "incendie hall",
                    affiliations = listOf("SDIS42", "test"),
                ),
            )
        assertEquals("#alerte 42 incendie hall #SDIS42 #test", wire)
    }

    @Test
    fun formatFinWithoutAffiliation() {
        assertEquals("#fin", formatPagerAlertCommand(PagerAlertPayload(kind = PagerAlertKind.FIN)))
    }

    @Test
    fun formatFinWithId() {
        assertEquals("#fin 42", formatPagerAlertCommand(PagerAlertPayload(kind = PagerAlertKind.FIN, alertId = 42u)))
    }

    @Test
    fun formatFinWithAffiliation() {
        assertEquals(
            "#fin #SDIS42",
            formatPagerAlertCommand(PagerAlertPayload(kind = PagerAlertKind.FIN, affiliation = "SDIS42")),
        )
    }

    @Test
    fun parseAffiliationInputSplits() {
        assertEquals(listOf("SDIS42", "test", "DEPT42"), parseAffiliationInput("SDIS42, test #DEPT42"))
    }

    @Test
    fun parseRoundTrip() {
        val raw = "#vigilance surveillance #test"
        val parsed = parsePagerAlertCommand(raw)!!
        assertEquals(PagerAlertKind.VIGILANCE, parsed.kind)
        assertEquals("surveillance", parsed.text)
        assertEquals("test", parsed.affiliation)
        assertEquals(listOf("test"), parsed.affiliations)
        assertEquals(raw, formatPagerAlertCommand(parsed))
    }

    @Test
    fun parseWithAlertIdAndMultiTags() {
        val raw = "#alerte 42 incendie hall #SDIS42 #test"
        val parsed = parsePagerAlertCommand(raw)!!
        assertEquals(PagerAlertKind.ALERTE, parsed.kind)
        assertEquals(42u, parsed.alertId)
        assertEquals("incendie hall", parsed.text)
        assertEquals(listOf("SDIS42", "test"), parsed.affiliations)
        assertEquals(raw, formatPagerAlertCommand(parsed))
    }

    @Test
    fun parseInvalid() {
        assertNull(parsePagerAlertCommand("hello"))
    }

    @Test
    fun parsePagerAckMinimal() {
        val ack = parsePagerAck("Pager ACK alerte 31/07 10:35")!!
        assertEquals(null, ack.alertId)
        assertEquals("31/07 10:35", ack.timeLabel)
        assertEquals("", ack.text)
        assertEquals(null, ack.latitude)
        assertEquals(null, ack.longitude)
    }

    @Test
    fun parsePagerAckWithIdTextAndGps() {
        val raw = "Pager ACK alerte #42 31/07 10:35 — incendie hall | 45.12345N 4.56789E"
        val ack = parsePagerAck(raw)!!
        assertEquals(42u, ack.alertId)
        assertEquals("31/07 10:35", ack.timeLabel)
        assertEquals("incendie hall", ack.text)
        assertEquals(45.12345, ack.latitude!!, 1e-6)
        assertEquals(4.56789, ack.longitude!!, 1e-6)
    }

    @Test
    fun parsePagerAckSouthernWestern() {
        val ack = parsePagerAck("Pager ACK alerte #7 01/01 00:01 | 12.5S 3.25W")!!
        assertEquals(7u, ack.alertId)
        assertEquals(-12.5, ack.latitude!!, 1e-6)
        assertEquals(-3.25, ack.longitude!!, 1e-6)
    }

    @Test
    fun formatPagerAckRoundTripWithIdTextAndGps() {
        val wire =
            formatPagerAck(
                alertId = 42u,
                timeLabel = "31/07 10:35",
                text = "incendie hall",
                latitude = 45.12345,
                longitude = 4.56789,
            )
        assertEquals("Pager ACK alerte #42 31/07 10:35 — incendie hall | 45.12345N 4.56789E", wire)
        val ack = parsePagerAck(wire)!!
        assertEquals(42u, ack.alertId)
        assertEquals("incendie hall", ack.text)
        assertEquals(45.12345, ack.latitude!!, 1e-6)
        assertEquals(4.56789, ack.longitude!!, 1e-6)
    }

    @Test
    fun formatPagerAckMinimal() {
        assertEquals("Pager ACK alerte 01/01 00:01", formatPagerAck(timeLabel = "01/01 00:01"))
    }

    @Test
    fun parsePagerAckInvalid() {
        assertNull(parsePagerAck("Pager OK #tagset"))
        assertNull(parsePagerAck("hello"))
    }
}
