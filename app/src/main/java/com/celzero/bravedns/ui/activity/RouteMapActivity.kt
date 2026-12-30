/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import com.celzero.bravedns.ui.compose.lines.Moving
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.ui.compose.lines.RoadActions
import com.celzero.bravedns.ui.compose.lines.RouteMapContent
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import kotlinx.coroutines.launch

/** Which app and which website takes which VPN, see [Roads]. */
class RouteMapActivity : PlainActivity(), RoadActions {
    private var map by mutableStateOf<RoadMap?>(null)
    private var apps by mutableStateOf<List<RoadApp>>(emptyList())

    @Composable
    override fun Content() {
        WhileVisible {
            map = Roads.read()
            if (apps.isEmpty()) apps = Roads.apps()
        }
        map?.let { RouteMapContent(it, apps, this) }
    }

    private fun change(what: suspend () -> Boolean) {
        lifecycleScope.launch {
            if (!what()) toastVpnFailed()
            map = Roads.read()
        }
    }

    override fun moveApps(uids: Set<Int>, road: String?) = change { uids.all { Roads.moveApp(it, road) } }

    override fun moveSite(site: String, road: String?): Boolean {
        val name = Roads.siteOf(site) ?: return false
        change { Roads.moveSite(name, road) }
        return true
    }

    override suspend fun past(what: Moving) = what.past()

    override fun moveRest(road: String) = change { SimpleMode.moveRest(road) }

    override fun openVpns() = startActivity(Intent(this, WgMainActivity::class.java))

    override fun openLayers() = startActivity(LayersActivity.intent(this))

    override fun prove() = startActivity(Intent(this, LeakTestActivity::class.java))
}
