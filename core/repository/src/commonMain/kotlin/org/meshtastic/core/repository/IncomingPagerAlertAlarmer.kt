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
package org.meshtastic.core.repository

/**
 * Platform hook for incoming Gaulix pager alert commands (`#alerte` / `#secours` / `#vigilance` / `#info`).
 *
 * Desktop / JVM: no-op. Android: wake screen, full-screen UI, Morse SOS alarm until ACK.
 */
fun interface IncomingPagerAlertAlarmer {
    fun onIncomingAlert(event: IncomingPagerAlertEvent)
}

/** Payload for [IncomingPagerAlertAlarmer] — wire text already validated as a pager command. */
data class IncomingPagerAlertEvent(
    val wireText: String,
    val kindWire: String,
    val alertId: UInt?,
    val alertText: String,
    val senderName: String,
    val fromNodeId: String,
    val channelIndex: Int,
    val contactKey: String,
)

/** Default no-op used by desktop and unit tests. */
object NoOpIncomingPagerAlertAlarmer : IncomingPagerAlertAlarmer {
    override fun onIncomingAlert(event: IncomingPagerAlertEvent) = Unit
}
