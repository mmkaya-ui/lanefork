/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.service.LeakTest
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.RouteWatch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.ui.compose.simple.LeakTestContent
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.launch

/** Shuts each VPN for a moment to see whether anything gets out, see [LeakTest]. */
class LeakTestActivity : PlainActivity() {
    private var map by mutableStateOf<RoadMap?>(null)
    private var state by mutableStateOf<LeakTest.State>(LeakTest.State.Idle)

    @Composable
    override fun Content() {
        WhileVisible { map = Roads.read() }
        val watch by RouteWatch.state.collectAsStateWithLifecycle()
        map?.let { LeakTestContent(state, LeakTest.testable(it), it.running, VpnController.isVpnLockdown(), ::run, ::openVpnSettings, watch = watch) }
    }

    private fun run() {
        if (state is LeakTest.State.Running) return
        state = LeakTest.State.Running("")
        lifecycleScope.launch { state = LeakTest.State.Done(LeakTest.run { state = LeakTest.State.Running(it) }) }
    }

    private fun openVpnSettings() {
        try {
            startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Utilities.showToastUiCentered(this, getString(R.string.mk_no_vpn_settings), android.widget.Toast.LENGTH_LONG)
        }
    }
}
