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
package com.celzero.bravedns.ui.activity

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celzero.bravedns.R
import com.celzero.bravedns.service.GuestShare
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.ui.BaseActivity
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.wireguard.GuestShareContent
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.isAtleastQ
import com.celzero.bravedns.util.handleFrostEffectIfNeeded
import org.koin.android.ext.android.inject

/** Shares one WireGuard tunnel with other devices, see [GuestShare]. */
class GuestShareActivity : BaseActivity() {
    private val persistentState by inject<PersistentState>()
    private var tunnels by mutableStateOf<List<Pair<GuestShare.WgTunnel, Boolean>>>(emptyList())
    private var waiting: GuestShare.WgTunnel? = null

    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val tunnel = waiting ?: return@registerForActivityResult
            waiting = null
            if (missingPermissions().isEmpty()) {
                GuestShare.start(this, tunnel)
            } else {
                Utilities.showToastUiCentered(this, getString(R.string.guest_err_permission), android.widget.Toast.LENGTH_LONG)
            }
        }

    private fun Context.isDarkThemeOn(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Themes.getCurrentTheme(isDarkThemeOn(), persistentState.theme), true)
        super.onCreate(savedInstanceState)
        handleFrostEffectIfNeeded(persistentState.theme)
        if (isAtleastQ()) {
            WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightNavigationBars =
                Themes.isActivityLightTheme(isDarkThemeOn(), persistentState.theme)
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            RethinkTheme {
                val state by GuestShare.state.collectAsStateWithLifecycle()
                GuestShareContent(state, tunnels, ::start) { GuestShare.stop(this) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tunnels = if (GuestShare.isSupported()) GuestShare.shareable() else emptyList()
        GuestShare.ensureRunning(this)
    }

    private fun start(tunnel: GuestShare.WgTunnel) {
        val missing = missingPermissions()
        if (missing.isEmpty()) {
            GuestShare.start(this, tunnel)
        } else {
            waiting = tunnel
            permissions.launch(missing.toTypedArray())
        }
    }

    private fun missingPermissions(): List<String> =
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
            else add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Utilities.isAtleast37()) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
}
