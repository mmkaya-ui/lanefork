/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.service.Layers
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.ui.compose.simple.LayersActions
import com.celzero.bravedns.ui.compose.simple.LayersContent
import com.celzero.bravedns.ui.compose.simple.LayersState
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What happens to a connection of one app, see [Layers]. */
class LayersActivity : PlainActivity(), LayersActions {
    private var state by mutableStateOf(LayersState())
    private var app: RoadApp? = null
    private var site: String? = null
    private var job: Job? = null

    @Composable
    override fun Content() {
        WhileVisible {
            if (state.apps.isEmpty()) start()
            look()
        }
        LayersContent(state, this)
    }

    private suspend fun start() {
        val apps = Roads.apps()
        val byId = apps.associateBy { it.uid }
        val asked = intent.getIntExtra(UID, 0)
        // those with a road of their own say the most, then those that were used last
        val own = Roads.read().roads.flatMap { r -> r.apps.take(OF_ONE_ROAD) }
        val chips = (own + Layers.latestApps(CHIPS).mapNotNull(byId::get)).distinctBy { it.uid }.take(CHIPS)
        if (app == null) app = byId[asked] ?: chips.firstOrNull() ?: apps.firstOrNull()
        state = state.copy(chips = chips, apps = apps)
    }

    private suspend fun look() {
        val of = app ?: return
        val name = site
        val map: RoadMap = Roads.read()
        val sites = Layers.sitesOf(of.uid)
        val way = Layers.read(of, name, map)
        // another one may have been picked in the meantime
        if (of == app && name == site) state = state.copy(sites = sites, way = way)
    }

    private fun lookAgain() {
        job?.cancel()
        job = lifecycleScope.launch { look() }
    }

    override fun pick(app: RoadApp) {
        this.app = app
        site = null
        lookAgain()
    }

    override fun ask(site: String?): Boolean {
        this.site = if (site == null) null else Roads.siteOf(site) ?: return false
        lookAgain()
        return true
    }

    override fun change(step: Layers.Step) {
        val of = app ?: return
        startActivity(when (step) {
            Layers.Step.APP -> return
            Layers.Step.RULES -> Intent(this, AppInfoActivity::class.java).putExtra(AppInfoActivity.INTENT_UID, of.uid)
            Layers.Step.LISTS -> Intent(this, BlocklistsActivity::class.java)
            Layers.Step.VPN -> Intent(this, RouteMapActivity::class.java)
            Layers.Step.INTERNET -> Intent(this, LeakTestActivity::class.java)
        })
    }

    companion object {
        private const val UID = "uid"
        private const val CHIPS = 5
        private const val OF_ONE_ROAD = 2

        fun intent(context: Context, uid: Int = 0) = Intent(context, LayersActivity::class.java).putExtra(UID, uid)
    }
}
