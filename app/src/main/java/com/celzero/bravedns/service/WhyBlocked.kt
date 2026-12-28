/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.database.ConnectionTracker
import com.celzero.bravedns.database.ConnectionTrackerRepository
import com.celzero.bravedns.database.DnsLog
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** What was held back lately, why, and how to let it through. */
object WhyBlocked : KoinComponent {
    enum class Cause {
        /** a blocklist names it */
        LIST,
        /** the DNS server of the user refuses to answer */
        SERVER,
        /** the user blocked this website or address */
        RULE,
        /** the user blocked this app */
        APP,
        /** a setting that holds for all apps */
        SETTING,
        /** it has to wait for its VPN */
        VPN,
        /** not blocked at all, the way out failed */
        NETWORK
    }

    /** [detail]: the lists, or the id of the [FirewallRuleset], that did it. */
    data class Item(
        val target: String,
        val isName: Boolean,
        val cause: Cause,
        val detail: String,
        val times: Int,
        val last: Long
    )

    /** [uid] is [UID_EVERYBODY] when it is not known which app asked. */
    data class AppItems(val uid: Int, val packageName: String, val name: String, val items: List<Item>) {
        val last: Long get() = items.maxOf { it.last }
        val times: Int get() = items.sumOf { it.times }
    }

    const val HOUR_MS = 60 * 60 * 1000L
    private const val HOUR_MIN = 60

    private val connections by inject<ConnectionTrackerRepository>()
    private val lookups by inject<DnsLogRepository>()

    suspend fun read(sinceMs: Long): List<AppItems> = withContext(Dispatchers.IO) {
        val since = System.currentTimeMillis() - sinceMs
        val rows = lookups.getBlockedDnsLogsSince(since).map(::row) + connections.getBlockedConnectionsSince(since).map(::row)
        group(rows)
    }

    internal data class Row(val uid: Int, val packageName: String, val name: String, val item: Item)

    internal fun group(rows: List<Row>): List<AppItems> =
        rows.groupBy { it.uid }.map { (uid, ofApp) ->
            val items = ofApp.groupBy { it.item.target }.map { (_, same) ->
                // the newest reason is the one that holds now
                val newest = same.maxBy { it.item.last }.item
                newest.copy(times = same.sumOf { it.item.times })
            }.sortedByDescending { it.last }
            val named = ofApp.firstOrNull { it.name.isNotEmpty() } ?: ofApp.first()
            AppItems(uid, named.packageName, named.name, items)
        }.sortedByDescending { it.last }

    internal fun row(d: DnsLog): Row {
        val cause = when {
            d.blockLists.isNotEmpty() -> Cause.LIST
            d.upstreamBlock -> Cause.SERVER
            else -> causeOf(d.blockedReason) ?: Cause.RULE
        }
        val known = d.uid > 0
        return Row(
            if (known) d.uid else UID_EVERYBODY, if (known) d.packageName else "", if (known) d.appName else "",
            Item(d.queryStr.trimEnd('.'), true, cause, d.blockLists.ifEmpty { d.blockedReason }, 1, d.time)
        )
    }

    internal fun row(c: ConnectionTracker): Row {
        val name = c.dnsQuery?.split(",")?.first()?.trim()?.trimEnd('.').orEmpty()
        val cause = causeOf(c.blockedByRule) ?: Cause.NETWORK
        return Row(
            if (c.uid > 0) c.uid else UID_EVERYBODY, c.packageName, c.appName,
            Item(name.ifEmpty { c.ipAddress }, name.isNotEmpty(), cause,
                if (cause == Cause.LIST) c.blocklists else c.blockedByRule, 1, c.timeStamp)
        )
    }

    /** Null when the id is none of a rule. */
    internal fun causeOf(rule: String): Cause? = when (FirewallRuleset.entries.find { it.id == rule }) {
        null -> null
        FirewallRuleset.RULE2G -> Cause.LIST
        FirewallRuleset.RULE2, FirewallRuleset.RULE2D, FirewallRuleset.RULE2E, FirewallRuleset.RULE2H -> Cause.RULE
        FirewallRuleset.RULE1, FirewallRuleset.RULE1C, FirewallRuleset.RULE1D, FirewallRuleset.RULE1E, FirewallRuleset.RULE1G -> Cause.APP
        FirewallRuleset.RULE1B, FirewallRuleset.RULE1F, FirewallRuleset.RULE3, FirewallRuleset.RULE4, FirewallRuleset.RULE5,
        FirewallRuleset.RULE6, FirewallRuleset.RULE7, FirewallRuleset.RULE10, FirewallRuleset.RULE11 -> Cause.SETTING
        FirewallRuleset.RULE17 -> Cause.VPN
        else -> Cause.NETWORK
    }

    /** Whether [allow] can do something about it, and whether it can do so for an hour. */
    fun canAllow(uid: Int, item: Item, forHour: Boolean): Boolean = when (item.cause) {
        Cause.LIST, Cause.SERVER -> item.isName
        Cause.RULE -> item.isName || (forHour && uid > 0)
        Cause.APP, Cause.SETTING -> uid > 0
        Cause.VPN -> uid > 0 && !forHour
        Cause.NETWORK -> false
    }

    /** Lets [item] of the app through, for an hour or for good. */
    suspend fun allow(uid: Int, item: Item, forHour: Boolean) = withContext(Dispatchers.IO) {
        if (!canAllow(uid, item, forHour)) return@withContext
        when (item.cause) {
            Cause.LIST, Cause.SERVER, Cause.RULE ->
                if (!item.isName) FirewallManager.updateTempAllowStatus(uid, HOUR_MIN)
                else if (forHour) TimedRules.allow(item.target, uid, HOUR_MS)
                else DomainRulesManager.changeStatus(item.target, uid, "", DomainRulesManager.DomainType.DOMAIN, DomainRulesManager.Status.TRUST)
            Cause.APP ->
                if (forHour) FirewallManager.updateTempAllowStatus(uid, HOUR_MIN)
                else FirewallManager.updateFirewallStatus(uid, FirewallManager.FirewallStatus.NONE, FirewallManager.ConnectionStatus.ALLOW)
            Cause.SETTING ->
                if (forHour) FirewallManager.updateTempAllowStatus(uid, HOUR_MIN)
                else FirewallManager.updateFirewallStatus(uid, FirewallManager.FirewallStatus.BYPASS_UNIVERSAL, FirewallManager.ConnectionStatus.ALLOW)
            Cause.VPN -> letOutside(uid, item)
            Cause.NETWORK -> Unit
        }
        // the app may otherwise wait a long time before it tries again
        VpnController.closeConnectionsIfNeeded(uid, "allowed")
    }

    private suspend fun letOutside(uid: Int, item: Item) {
        val ownRoad = if (item.isName) AddressRoutes.forDomain(uid, item.target) else null
        // the road belongs to the website, so the rest of the app stays where it is
        if (ownRoad?.mode == AddressRoute.Mode.VIA) {
            DomainRulesManager.setRoute(uid, item.target, DomainRulesManager.DomainType.DOMAIN, AddressRoute.DIRECT)
        } else {
            Roads.moveApp(uid, Roads.OUTSIDE)
        }
    }
}
