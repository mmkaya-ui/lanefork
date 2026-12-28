/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnServers
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.ui.BaseActivity
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.wireguard.VpnServersContent
import com.celzero.bravedns.ui.compose.wireguard.VpnServersState
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.isAtleastQ
import com.celzero.bravedns.util.handleFrostEffectIfNeeded
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** Picks another server of the same service for a VPN, see [VpnServers]. */
class VpnServersActivity : BaseActivity() {
    private val persistentState by inject<PersistentState>()
    private var state by mutableStateOf(VpnServersState("", ""))
    private var id = -1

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
        id = intent.getIntExtra(EXTRA_ID, -1)
        setContent { RethinkTheme { VpnServersContent(state, ::load, ::pick) } }
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            // Android may have closed the app since, and the VPNs are read when it starts
            if (WireguardManager.getConfigById(id) == null) WireguardManager.load(forceRefresh = false)
            val config = WireguardManager.getConfigById(id)
            val service = VpnServers.serviceOf(config)
            if (config == null || service == null) {
                finish()
                return@launch
            }
            state = VpnServersState(service.title, config.getName())
            val places = VpnServers.load(service)
            state = state.copy(places = places, failed = places == null, current = VpnServers.placeOf(config, places.orEmpty())?.id)
        }
    }

    private fun pick(place: VpnServers.Place) {
        state = state.copy(moving = place.id)
        lifecycleScope.launch {
            val done = VpnServers.use(id, place, state.places.orEmpty())
            val config = WireguardManager.getConfigById(id)
            state = state.copy(moving = null, current = if (done) place.id else state.current, vpn = config?.getName() ?: state.vpn)
            val said = if (done) getString(R.string.srv_done, place.city) else getString(R.string.srv_not_done)
            Utilities.showToastUiCentered(this@VpnServersActivity, said, Toast.LENGTH_LONG)
        }
    }

    companion object {
        private const val EXTRA_ID = "id"

        fun intent(context: Context, id: Int): Intent = Intent(context, VpnServersActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
