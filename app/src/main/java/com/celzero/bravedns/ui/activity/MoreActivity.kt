/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import kotlinx.coroutines.delay
import com.celzero.bravedns.service.Preview
import androidx.compose.runtime.produceState
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.service.DomainRulesManager
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.service.FirewallManager
import com.celzero.bravedns.service.NewVersion
import com.celzero.bravedns.service.PlainWords
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.service.WeeklyNote
import com.celzero.bravedns.ui.compose.simple.MoreContent
import com.celzero.bravedns.ui.compose.simple.Place
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import kotlinx.coroutines.launch

/** Finds a setting by what it does, or does what a short sentence says. */
class MoreActivity : PlainActivity() {
    private var map by mutableStateOf(RoadMap())
    private var apps: List<RoadApp> = emptyList()
    private var reading by mutableStateOf<PlainWords.Reading?>(null)
    private var done by mutableStateOf(false)
    private var weekly by mutableStateOf(false)
    private var versions by mutableStateOf<Boolean?>(null)

    @Composable
    override fun Content() {
        WhileVisible {
            map = Roads.read()
            weekly = persistentState.weeklyNote
            versions = persistentState.versionNote.takeIf { BuildConfig.UPDATE_NOTICE }
            if (apps.isEmpty()) apps = Roads.apps()
        }
        val orders = reading?.orders.orEmpty()
        val past by produceState(emptyMap<PlainWords.Order, Preview.Effect>(), orders) {
            // not for every letter that is typed
            if (orders.isNotEmpty()) delay(PAUSE_IN_TYPING_MS)
            value = orders.mapNotNull { o -> Preview.of(o, map)?.let { o to it } }.toMap()
        }
        val turnVersions = { on: Boolean ->
            versions = on
            NewVersion.turn(this, on)
        }
        MoreContent(reading, done, map, weekly, ::read, ::carryOut, ::open, past, versions, turnVersions) { on ->
            weekly = on
            WeeklyNote.turn(this, on)
        }
    }

    private companion object {
        const val PAUSE_IN_TYPING_MS = 300L
    }

    private fun read(text: String) {
        done = false
        reading = PlainWords.read(text, apps, map)
    }

    private fun carryOut() {
        val orders = reading?.orders.orEmpty()
        lifecycleScope.launch {
            if (orders.all { carryOut(it) }) done = true else toastVpnFailed()
            map = Roads.read()
        }
    }

    private suspend fun carryOut(o: PlainWords.Order): Boolean = when (val w = o.what) {
        is PlainWords.What.App -> when (o.verb) {
            PlainWords.Verb.SEND -> Roads.moveApp(w.app.uid, o.road)
            PlainWords.Verb.BLOCK -> setFirewall(w.app.uid, FirewallManager.ConnectionStatus.BOTH)
            PlainWords.Verb.ALLOW -> setFirewall(w.app.uid, FirewallManager.ConnectionStatus.ALLOW)
        }
        is PlainWords.What.Site -> when (o.verb) {
            PlainWords.Verb.SEND -> w.names.all { Roads.moveSite(it, o.road) }
            PlainWords.Verb.BLOCK -> setSites(w.names, DomainRulesManager.Status.BLOCK)
            PlainWords.Verb.ALLOW -> setSites(w.names, DomainRulesManager.Status.TRUST)
        }
    }

    private suspend fun setFirewall(uid: Int, connections: FirewallManager.ConnectionStatus): Boolean {
        FirewallManager.updateFirewallStatus(uid, FirewallManager.FirewallStatus.NONE, connections)
        VpnController.closeConnectionsIfNeeded(uid, "words")
        return true
    }

    private suspend fun setSites(names: List<String>, status: DomainRulesManager.Status): Boolean {
        names.forEach {
            DomainRulesManager.changeStatus(it, UID_EVERYBODY, "", DomainRulesManager.DomainType.DOMAIN, status)
            DomainRulesManager.changeStatus("*.$it", UID_EVERYBODY, "", DomainRulesManager.DomainType.WILDCARD, status)
        }
        VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, "words")
        return true
    }

    private fun open(p: Place) = startActivity(Intent(this, when (p) {
        Place.BLOCKING -> BlocklistsActivity::class.java
        Place.ROUTER -> HomeDnsActivity::class.java
        Place.VPNS -> WgMainActivity::class.java
        Place.LINES -> RouteMapActivity::class.java
        Place.LEAKS -> LeakTestActivity::class.java
        Place.WHY -> WhyActivity::class.java
        Place.LAYERS -> LayersActivity::class.java
        Place.MOVE -> MoveInActivity::class.java
        Place.DAYS -> EarlierActivity::class.java
        Place.PLACES -> PlacesActivity::class.java
        Place.PACKS -> PacksActivity::class.java
        Place.UPDATES -> UpdateWatchActivity::class.java
        Place.GUESTS -> GuestShareActivity::class.java
        Place.DNS -> DnsDetailActivity::class.java
        Place.APPS -> AppListActivity::class.java
        Place.FIREWALL -> FirewallActivity::class.java
        Place.NETWORK -> TunnelSettingsActivity::class.java
        Place.PROXY -> ProxySettingsActivity::class.java
        Place.CENSORSHIP -> AntiCensorshipActivity::class.java
        Place.LOGS -> NetworkLogsActivity::class.java
        Place.LOOK -> MiscSettingsActivity::class.java
    }))
}
