/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.service.WireguardManager.Use
import com.celzero.bravedns.util.Constants.Companion.RETHINK_PACKAGE
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.bravedns.util.uninterrupted
import com.celzero.firestack.backend.Backend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** An app, or several that share an id and therefore always travel together. */
data class RoadApp(val uid: Int, val packageName: String, val name: String)

/**
 * A way out of the phone: one VPN, or the open internet when [id] is [Roads.OUTSIDE].
 *
 * [takesRest]: apps that were not given a road go here.
 * [waits]: what belongs here stops while the VPN is down, instead of going outside.
 */
data class Road(
    val id: String,
    val name: String,
    val state: State,
    val takesRest: Boolean = false,
    val waits: Boolean = false,
    val apps: List<RoadApp> = emptyList(),
    val sites: List<String> = emptyList()
) {
    enum class State {
        /** switched off, or this app itself is off */
        OFF,
        STARTING,
        RUNS,
        DOWN
    }
}

data class RoadMap(val running: Boolean = false, val roads: List<Road> = emptyList()) {
    val vpns: List<Road> get() = roads.filter { it.id != Roads.OUTSIDE }
    val outside: Road? get() = roads.firstOrNull { it.id == Roads.OUTSIDE }
}

/**
 * Which app and which website takes which VPN, read from and written to the same settings that
 * the detailed screens use.
 */
object Roads {
    const val OUTSIDE = AddressRoute.DIRECT

    suspend fun read(): RoadMap = withContext(Dispatchers.IO) {
        val apps = apps()
        val byKey = apps.groupBy { it.uid }
        val excluded = excludedUids()
        val sites = sites()
        val one = WireguardManager.oneWireGuardEnabled()
        val running = VpnController.isOn()
        val vpns = WireguardManager.getAllMappings().sortedBy { it.id }.map { m ->
            val id = ID_WG_BASE + m.id
            val takesRest = m.isActive && (m.oneWireGuard || (m.isCatchAll && !one))
            Road(
                id, m.name.ifEmpty { id }, stateOf(id, m.isActive, running), takesRest,
                waits = m.isLockdown || (m.isActive && m.oneWireGuard && !m.isSplitProxy),
                apps = byKey.filter { (uid, _) -> uid !in excluded && id in ProxyManager.getProxyIdsForApp(uid) }.map { it.value.first() }.sortedBy { it.name.lowercase() },
                sites = sites.filter { it.second.mode == AddressRoute.Mode.VIA && id in it.second.tunnels }.map { it.first }.distinct().sorted()
            )
        }
        val outside = Road(
            OUTSIDE, "", if (running) Road.State.RUNS else Road.State.OFF,
            takesRest = vpns.none { it.takesRest },
            apps = byKey.filter { it.key in excluded }.map { it.value.first() }.sortedBy { it.name.lowercase() },
            sites = sites.filter { it.second.mode == AddressRoute.Mode.DIRECT }.map { it.first }.distinct().sorted()
        )
        RoadMap(running, vpns + outside)
    }

    private suspend fun stateOf(id: String, active: Boolean, running: Boolean): Road.State {
        if (!active || !running) return Road.State.OFF
        val status = VpnController.getProxyStatusById(id).first
        val stats = VpnController.getProxyStats(id) ?: return stateOf(status, 0L, 0L, 0L)
        return stateOf(status, stats.lastOK, System.currentTimeMillis() - stats.since, stats.tx)
    }

    /**
     * The engine calls a VPN "up" or "idle" from its start on, and again and again later, even if the
     * server never answers. So only one that has answered, at [lastOk], is said to run.
     * [age]: how long ago it was started. [sent]: how many bytes went to the server since.
     */
    internal fun stateOf(status: Int?, lastOk: Long, age: Long, sent: Long): Road.State {
        val said = stateOf(status)
        if (lastOk > 0L || status == null || status == Backend.TPU || status == Backend.END) return said
        if (age in 0 until FIRST_WORD_MS) return Road.State.STARTING
        // not asked yet, so it cannot have failed to answer
        return if (sent <= 0L && said != Road.State.DOWN) Road.State.STARTING else Road.State.DOWN
    }

    // it asks every five seconds
    private const val FIRST_WORD_MS = 30_000L

    internal fun stateOf(status: Int?): Road.State = when (status) {
        // idle is fine: the VPN wakes up with the first packet
        Backend.TOK, Backend.TZZ -> Road.State.RUNS
        Backend.TUP -> Road.State.STARTING
        else -> Road.State.DOWN
    }

    /** Every installed app that can be given a road, one per id, by name. Not Lanefork: it always goes outside, as it carries the VPNs. */
    suspend fun apps(): List<RoadApp> =
        FirewallManager.getAppInfoSnapshot().values
            .filter { it.uid > 0 && it.tombstoneTs <= 0L && it.packageName != RETHINK_PACKAGE && !FirewallManager.isUnknownPackage(it.uid) }
            .groupBy { it.uid }
            .map { (uid, same) -> same.minBy { it.appName.length }.let { RoadApp(uid, it.packageName, it.appName) } }
            .sortedBy { it.name.lowercase() }

    private suspend fun excludedUids(): Set<Int> =
        FirewallManager.getAppInfoSnapshot().values.filter { it.isProxyExcluded }.map { it.uid }.toSet()

    /** Websites with a road of their own that holds for all apps; "*.name" and "name" count as one. */
    private suspend fun sites(): List<Pair<String, AddressRoute>> =
        DomainRulesManager.getDomainsByUid(UID_EVERYBODY).mapNotNull { cd ->
            AddressRoute.parse(cd.proxyId)?.let { cd.domain.removePrefix("*.") to it }
        }

    /**
     * Sends an app over [road], or with the rest when it is null. A VPN that is off is switched
     * on; false when that cannot be done.
     */
    suspend fun moveApp(uid: Int, road: String?): Boolean = uninterrupted {
        if (road != null && road != OUTSIDE && !turnOn(road)) return@uninterrupted false
        val packages = FirewallManager.getPackageNamesByUid(uid)
        // the new road comes first: an app without any would go outside for a moment
        if (road != null && road != OUTSIDE) {
            val name = nameOf(road)
            packages.forEach { ProxyManager.addProxyToApp(uid, it, road, name) }
        }
        packages.forEach { pkg ->
            ProxyManager.getProxyIdsForApp(uid, pkg).filter { it.startsWith(ID_WG_BASE) && it != road }
                .forEach { ProxyManager.removeProxyFromApp(uid, pkg, it) }
        }
        FirewallManager.setProxyExcluded(uid, road == OUTSIDE)
        // open connections would otherwise stay on their old road
        VpnController.closeConnectionsIfNeeded(uid, "road-changed")
        true
    }

    /**
     * Sends a website and everything below its name over [road], for all apps, or wherever the
     * asking app goes when it is null. False when [site] is no name of a website.
     */
    suspend fun moveSite(site: String, road: String?): Boolean = uninterrupted {
        val name = siteOf(site) ?: return@uninterrupted false
        if (road != null && road != OUTSIDE && !turnOn(road)) return@uninterrupted false
        val route = when (road) {
            null -> null
            OUTSIDE -> AddressRoute(AddressRoute.Mode.DIRECT)
            else -> AddressRoute(AddressRoute.Mode.VIA, listOf(road))
        }
        put(name, DomainRulesManager.DomainType.DOMAIN, route)
        put("*.$name", DomainRulesManager.DomainType.WILDCARD, route)
        VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, "road-changed")
        true
    }

    private suspend fun put(domain: String, type: DomainRulesManager.DomainType, route: AddressRoute?) {
        if (route != null) {
            DomainRulesManager.setRoute(UID_EVERYBODY, domain, type, route.encode())
            return
        }
        val rule = DomainRulesManager.getObj(UID_EVERYBODY, domain) ?: return
        // a rule that also blocks or trusts the name stays
        if (rule.status == DomainRulesManager.Status.NONE.id) DomainRulesManager.deleteDomain(rule)
        else DomainRulesManager.setRoute(UID_EVERYBODY, domain, type, "")
    }

    /** "https://www.Netflix.com/browse" to "netflix.com"; null when there is no such name in it. */
    fun siteOf(text: String): String? {
        val link = Regex("""https?://\S+""", RegexOption.IGNORE_CASE).find(text)?.value ?: text.trim()
        val host = link.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').trim().trimEnd('.').removePrefix("*.")
            .lowercase(Locale.ROOT).removePrefix("www.")
        if (host.isEmpty() || '.' !in host || host.any { it.isWhitespace() }) return null
        val checked = DomainRulesManager.validateDomainInput(host, DomainRulesManager.DomainType.DOMAIN)
        return (checked as? DomainRulesManager.DomainValidationResult.Valid)?.normalizedDomain
    }

    fun nameOf(road: String): String =
        idOf(road)?.let { WireguardManager.getConfigName(it) }.orEmpty().ifEmpty { road }

    fun idOf(road: String): Int? =
        road.takeIf { it.startsWith(ID_WG_BASE) }?.removePrefix(ID_WG_BASE)?.toIntOrNull()

    /** Switches a VPN off, or on again the way it ran before. False when it cannot start. */
    suspend fun toggle(road: String): Boolean {
        val id = idOf(road) ?: return false
        val m = WireguardManager.getAllMappings().find { it.id == id } ?: return false
        when {
            // as an ordinary one it would come back without the apps that it had: all of them
            m.oneWireGuard && !m.isActive -> return WireguardManager.canEnableProxy(id) && WireguardManager.switchOneWireGuard(id)
            m.oneWireGuard -> WireguardManager.disableConfig(m)
            // apps that wait for this VPN when it drops also wait while it is switched off here
            m.isActive -> WireguardManager.setUse(id, active = false, catchAll = m.isCatchAll, lockdown = m.isLockdown)
            else -> return turnOn(road)
        }
        return true
    }

    /**
     * Whether the VPNs run side by side, each for what was given to it, and not a single one for
     * everything. While none runs: whether they did so last, or have something of their own.
     */
    suspend fun sideBySide(): Boolean {
        val all = WireguardManager.getAllMappings()
        if (all.any { it.isActive }) return !WireguardManager.oneWireGuardEnabled()
        if (all.any { it.oneWireGuard }) return false
        return all.any { it.isCatchAll || it.isLockdown } || read().vpns.any { it.apps.isNotEmpty() || it.sites.isNotEmpty() }
    }

    /** False when there is no such VPN, or another one with the same key runs already. */
    suspend fun turnOn(road: String): Boolean {
        val id = idOf(road) ?: return false
        val m = WireguardManager.getAllMappings().find { it.id == id } ?: return false
        if (!m.isActive && !WireguardManager.canEnableProxy(id)) return false
        // while a single VPN takes everything, no other road counts
        val uses = WireguardManager.getAllMappings().filter { it.isActive && it.oneWireGuard && it.id != id }
            .associate { it.id to Use(active = true, catchAll = true, lockdown = it.isLockdown || !it.isSplitProxy) }
        // the simple screens have one answer for all VPNs to what happens when one drops
        val waits = m.isLockdown || SimpleMode.isOn() && SimpleMode.stopsOnDrop()
        WireguardManager.setUses(if (m.isActive) uses else uses + (id to Use(active = true, catchAll = m.isCatchAll, lockdown = waits)))
        return true
    }
}
