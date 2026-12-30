/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.firestack.backend.Backend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * What happens to a connection of one app, step by step and in the order in which it is really
 * decided: the user's own rules, the blocklists, the VPN. The answers come from the code that
 * decides about real connections, so this cannot tell another story than what happens.
 */
object Layers : KoinComponent {
    /** Why nothing here looks at the connection at all. */
    enum class Past { OFF, PAUSED, LEFT_ALONE }

    enum class Rule {
        NONE,
        /** the user blocked the app */
        APP,
        /** the user blocked the website */
        SITE,
        /** a setting that holds for all apps blocks it */
        SETTING,
        /** the user trusts the app or the website, so the blocklists are not asked */
        TRUSTED;

        val stops get() = this == APP || this == SITE || this == SETTING
    }

    enum class Lists {
        OFF,
        /** no website is named, so there is nothing to look up yet */
        ASKED,
        CLEAR,
        LISTED,
        /** not asked, as the user trusts this one */
        SKIPPED
    }

    /**
     * [roads]: the ways out in the order in which they are tried. A VPN that is down or off is
     * passed over; when nothing is left, the connection waits.
     */
    data class Way(
        val app: RoadApp,
        val site: String? = null,
        val past: Past? = null,
        val rule: Rule = Rule.NONE,
        val lists: Lists = Lists.OFF,
        val listNames: String = "",
        val roads: List<Road> = emptyList()
    ) {
        /** Where it goes while the VPN [broken] does not work; null when it waits. */
        fun road(broken: String? = null): Road? =
            roads.firstOrNull { it.id == Roads.OUTSIDE || (it.id != broken && (it.state == Road.State.RUNS || it.state == Road.State.STARTING)) }

        val step: Step get() = when {
            past != null -> Step.INTERNET
            rule.stops -> Step.RULES
            lists == Lists.LISTED -> Step.LISTS
            else -> Step.INTERNET
        }

        /** The last step it reaches while the VPN [broken] does not work. */
        fun end(broken: String? = null): Step = if (step == Step.INTERNET && past == null && road(broken) == null) Step.VPN else step
    }

    enum class Step { APP, RULES, LISTS, VPN, INTERNET }

    private val lookups by inject<DnsLogRepository>()

    private const val RECENT = 40
    private const val PASSED = 3
    private const val HELD = 2

    /** A few names the app asked for lately, some of them held back if there are any. */
    suspend fun sitesOf(uid: Int): List<String> = withContext(Dispatchers.IO) { pick(lookups.latestNames(uid, RECENT).map { it.name to it.held }) }

    internal fun pick(latest: List<Pair<String, Boolean>>): List<String> {
        val (held, passed) = latest.map { it.first.trimEnd('.') to it.second }.filter { it.first.isNotEmpty() }.partition { it.second }
        return (passed.take(PASSED) + held.take(HELD)).map { it.first }.distinct()
    }

    /** Apps that asked for something lately, the last one first. */
    suspend fun latestApps(count: Int): List<Int> = withContext(Dispatchers.IO) { lookups.latestApps(count) }

    suspend fun read(app: RoadApp, site: String?, map: RoadMap): Way = withContext(Dispatchers.IO) {
        when {
            !VpnController.isOn() -> return@withContext Way(app, site, Past.OFF)
            // whoever is blocked stays blocked during a pause
            VpnController.isAppPaused() -> return@withContext if (FirewallManager.isUidFirewalled(app.uid)) Way(app, site, rule = Rule.APP) else Way(app, site, Past.PAUSED)
            FirewallManager.appStatus(app.uid) == FirewallManager.FirewallStatus.EXCLUDE -> return@withContext Way(app, site, Past.LEFT_ALONE)
        }
        val said = ConnectionSimulator.simulate(ConnectionSimulator.SimulationInput(site.orEmpty(), LeakTest.ANY_IP, app.uid))
        val by = if (said.blocked) said.dnsDecision?.rule ?: said.steps.last().rule else null
        val roads = VpnController.roadsFor(app.uid, site.orEmpty(), LeakTest.ANY_IP, LeakTest.HTTPS) ?: return@withContext Way(app, site, Past.OFF)
        wayOf(app, site, said.blocked, by, said.dnsDecision?.noblock == true, Blocklists.enabledCount() > 0, site?.let(Blocklists::labelsFor).orEmpty(), roadsOf(roads, map))
    }

    internal fun wayOf(
        app: RoadApp, site: String?, blocked: Boolean, by: FirewallRuleset?, trusted: Boolean, listsOn: Boolean, listNames: String, roads: List<Road>
    ): Way {
        val cause = if (blocked) WhyBlocked.causeOf(by?.id.orEmpty()) ?: WhyBlocked.Cause.SETTING else null
        val rule = when (cause) {
            null, WhyBlocked.Cause.LIST -> if (trusted) Rule.TRUSTED else Rule.NONE
            WhyBlocked.Cause.APP -> Rule.APP
            WhyBlocked.Cause.RULE -> Rule.SITE
            else -> Rule.SETTING
        }
        val lists = when {
            cause == WhyBlocked.Cause.LIST -> Lists.LISTED
            !listsOn -> Lists.OFF
            trusted -> Lists.SKIPPED
            site == null -> Lists.ASKED
            else -> Lists.CLEAR
        }
        return Way(app, site, null, rule, lists, if (lists == Lists.LISTED) listNames else "", roads)
    }

    /** The answer of the tunnel, as roads: it takes the first one that is up, and "nothing said" is outside. */
    internal fun roadsOf(ids: List<String>, map: RoadMap): List<Road> {
        val out = mutableListOf<Road>()
        ids.ifEmpty { listOf(Backend.Base) }.forEach { id ->
            when (id) {
                Backend.Block, Backend.BlockAll -> return out
                Backend.Base, Backend.Exit, Backend.Auto -> return (out + (map.outside ?: Road(Roads.OUTSIDE, "", Road.State.RUNS))).distinctBy { it.id }
                else -> out += map.roads.firstOrNull { it.id == id } ?: Road(id, otherName(id), Road.State.RUNS)
            }
        }
        return out.distinctBy { it.id }
    }

    private fun otherName(id: String) = when {
        id.startsWith(ProxyManager.ID_ORBOT_BASE) -> "Orbot"
        id.startsWith(ProxyManager.ID_S5_BASE) -> "SOCKS5"
        id.startsWith(ProxyManager.ID_HTTP_BASE) -> "HTTP proxy"
        else -> id
    }
}
