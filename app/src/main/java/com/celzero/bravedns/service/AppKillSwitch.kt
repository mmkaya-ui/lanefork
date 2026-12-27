/*
 * Copyright 2026 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.service

import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The app-level kill switch: apps listed here never connect outside a tunnel. An app with
 * tunnels of its own is held to those; any other app may use the "all apps" tunnels.
 *
 * Kept by package name, as an app gets a new uid when it is installed again.
 */
object AppKillSwitch : KoinComponent {
    private const val SEP = ","
    private val persistentState by inject<PersistentState>()

    private fun packages(): Set<String> =
        persistentState.vpnOnlyApps.split(SEP).filter { it.isNotEmpty() }.toSet()

    suspend fun isOn(uid: Int): Boolean {
        val pkgs = packages()
        if (pkgs.isEmpty()) return false
        return FirewallManager.getPackageNamesByUid(uid).any { it in pkgs }
    }

    /** Apps that share a uid also share connections, so they are switched together. */
    suspend fun set(uid: Int, on: Boolean) {
        val names = FirewallManager.getPackageNamesByUid(uid).toSet()
        val pkgs = if (on) packages() + names else packages() - names
        persistentState.vpnOnlyApps = pkgs.sorted().joinToString(SEP)
    }

    /**
     * @param own proxies mapped to the app that can be used now
     * @param all [own] and the catch-all proxies
     * @param mapped every proxy mapped to the app, whether or not it can be used now
     */
    fun pick(own: List<String>, all: List<String>, mapped: Collection<String>): List<String> {
        // in one-wireguard mode, app mappings do not count and everything uses the one tunnel
        val heldToOwn = mapped.isNotEmpty() && !WireguardManager.oneWireGuardEnabled()
        return if (heldToOwn) own else all
    }
}
