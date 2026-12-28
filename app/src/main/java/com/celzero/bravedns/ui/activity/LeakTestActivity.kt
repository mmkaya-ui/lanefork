/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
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
        map?.let { LeakTestContent(state, LeakTest.testable(it), it.running, VpnController.isVpnLockdown(), ::run, ::openVpnSettings) }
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
