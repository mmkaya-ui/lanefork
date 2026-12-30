/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.AndroidUidConfig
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

    fun isUsed(): Boolean = packages().isNotEmpty()

    suspend fun isOn(uid: Int): Boolean {
        val pkgs = packages()
        if (pkgs.isEmpty()) return false
        val names = FirewallManager.getPackageNamesByUid(uid)
        // an app that is not known yet may be one of them, see TunFirewallManager#awaitNewApp
        return if (names.isEmpty()) AndroidUidConfig.isUidAppRange(uid) else names.any { it in pkgs }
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
