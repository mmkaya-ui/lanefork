/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.service.Places
import com.celzero.bravedns.ui.compose.simple.PlacesActions
import com.celzero.bravedns.ui.compose.simple.PlacesContent
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import com.celzero.bravedns.util.SsidPermissionManager
import kotlinx.coroutines.launch

/** A VPN everywhere except in the Wi-Fi networks that the user trusts, see [Places]. */
class PlacesActivity : PlainActivity(), PlacesActions {
    private var state by mutableStateOf<Places.State?>(null)
    private var current by mutableStateOf<String?>(null)
    private var mayRead by mutableStateOf(false)

    @Composable
    override fun Content() {
        WhileVisible {
            mayRead = SsidPermissionManager.hasRequiredPermissions(this)
            current = currentWifi()
            state = Places.read()
        }
        state?.let { PlacesContent(it, current, mayRead, this) }
    }

    @Suppress("DEPRECATION") // the newer way answers only while listening to network changes
    private fun currentWifi(): String? {
        if (!SsidPermissionManager.hasForegroundPermissions(this)) return null
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        return wifi?.connectionInfo?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }
    }

    override fun turn(on: Boolean, vpn: String, names: List<String>) {
        lifecycleScope.launch {
            if (!on) Places.turnOff(vpn) else if (!Places.turnOn(vpn, names)) toastVpnFailed()
            state = Places.read()
        }
    }

    // the system shows these one after the other: first location at all, then also in the background
    override fun askLocation() {
        if (!SsidPermissionManager.hasForegroundPermissions(this)) SsidPermissionManager.requestSsidPermissions(this)
        else SsidPermissionManager.requestBackgroundLocationPermission(this)
    }

    override fun addVpn() = startActivity(Intent(this, WgMainActivity::class.java))
}
