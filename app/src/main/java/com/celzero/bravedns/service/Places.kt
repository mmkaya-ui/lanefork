/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.data.SsidItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything goes through one VPN, except in the Wi-Fi networks that the user trusts. */
object Places {
    data class State(val vpns: List<Road> = emptyList(), val vpn: String? = null, val on: Boolean = false, val trusted: List<String> = emptyList())

    suspend fun read(): State = withContext(Dispatchers.IO) {
        val map = Roads.read()
        val rest = map.vpns.firstOrNull { it.takesRest }
        val chosen = rest ?: map.vpns.firstOrNull()
        val m = chosen?.let { r -> WireguardManager.getAllMappings().find { it.id == Roads.idOf(r.id) } }
        val names = SsidItem.parseStorageList(m?.ssids.orEmpty()).filter { !it.type.isEqual }.map { it.name }
        State(map.vpns, chosen?.id, rest != null && m?.ssidEnabled == true && names.isNotEmpty(), names)
    }

    /** False when the VPN cannot be switched on. */
    suspend fun turnOn(vpn: String, trusted: List<String>): Boolean = withContext(Dispatchers.IO) {
        val id = Roads.idOf(vpn) ?: return@withContext false
        val names = trusted.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (names.isEmpty()) return@withContext false
        // the names first, so that there is no moment in which the VPN runs without them
        WireguardManager.updateSsids(id, SsidItem.toStorageList(names.map { SsidItem(it, SsidItem.SsidType.NOTEQUAL_EXACT) }))
        WireguardManager.updateSsidEnabled(id, true)
        SimpleMode.setVpnFor(SimpleMode.VpnFor.EVERYTHING, vpn)
    }

    /** The VPN is used everywhere again. */
    suspend fun turnOff(vpn: String) = withContext(Dispatchers.IO) {
        val id = Roads.idOf(vpn) ?: return@withContext
        WireguardManager.updateSsidEnabled(id, false)
    }
}
