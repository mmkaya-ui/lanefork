/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import android.content.Context
import android.os.Build
import android.security.advancedprotection.AdvancedProtectionManager
import androidx.annotation.RequiresApi
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.CustomDomainRepository
import com.celzero.bravedns.database.CustomIpRepository
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.service.WireguardManager.Use
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.bravedns.util.uninterrupted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.Calendar

/**
 * Five choices over the settings that the detailed screens show in full. Nothing is stored twice:
 * each choice is read from those settings and written back to them, so going back and forth
 * between the simple and the detailed view changes nothing.
 */
object SimpleMode : KoinComponent {
    const val SIMPLE = "simple"
    const val ADVANCED = "advanced"

    /** [lists]: the blocklists that make up a level, and whether their short version is used. */
    enum class Blocking(whole: Map<String, Boolean>, play: Map<String, Boolean>) {
        OFF(emptyMap(), emptyMap()),
        LIGHT(mapOf("hz_light" to true), mapOf("hz_tifmini" to false)),
        BALANCED(mapOf("hz_pro" to true), mapOf("hz_tifmed" to false)),
        STRICT(mapOf("hz_proplus" to true, "hz_tifmini" to false), mapOf("hz_tif" to false, "hz_fake" to false));

        internal val lists = if (BuildConfig.AD_BLOCKING) whole else play
    }

    enum class VpnFor {
        NOTHING,
        EVERYTHING,
        CHOSEN
    }

    private val VPN_HATERS = listOf("bank", "netflix", "disneyplus", "paypal", "wallet", "ziraat", "garanti",
        "yapikredi", "papara", "sparkasse", "revolut", "monzo", "chase", "hulu", "iplayer", "exxen", "blutv")

    data class State(
        val map: RoadMap = RoadMap(),
        /** null: lists were chosen one by one, and none of the levels fits */
        val blocking: Blocking? = Blocking.BALANCED,
        val vpnFor: VpnFor = VpnFor.NOTHING,
        /** the VPN that the choice is about, if there is any */
        val vpn: String? = null,
        val stopOnDrop: Boolean = true,
        val routerFilter: Boolean = false,
        /** blocked since midnight, or null when nothing is written down */
        val blockedToday: Int? = null,
        /** settings that are on and that simple mode does not show */
        val extras: Int = 0,
        /** the server of [vpn] can be changed, see [VpnServers] */
        val movable: Boolean = false
    ) {
        val road: Road? get() = map.vpns.firstOrNull { it.id == vpn }
    }

    private val persistentState by inject<PersistentState>()
    private val appConfig by inject<AppConfig>()
    private val domains by inject<CustomDomainRepository>()
    private val ips by inject<CustomIpRepository>()
    private val dnsLogs by inject<DnsLogRepository>()

    /** Counts how often the view was changed, for screens that have to follow. */
    val changes = MutableStateFlow(0)

    /** Whoever used the app before it had a simple view keeps the view they know. */
    fun isOn(): Boolean = persistentState.homeStyle == SIMPLE

    /** What the owner answered to "when the VPN drops", for VPNs that are switched on from now on. */
    fun stopsOnDrop(): Boolean = persistentState.stopWhenVpnDrops

    fun turn(on: Boolean) {
        persistentState.homeStyle = if (on) SIMPLE else ADVANCED
        changes.update { it + 1 }
    }

    /** The first start after installing: simple, with blocking on. */
    fun startFresh(context: Context) {
        turn(true)
        if (Blocklists.choices().isEmpty()) {
            setBlocking(if (isAdvancedProtectionOn(context)) Blocking.STRICT else Blocking.BALANCED)
        }
    }

    /** Whether the owner switched on Android's own Advanced Protection (Android 16 and later). */
    private fun isAdvancedProtectionOn(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && askAdvancedProtection(context)

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun askAdvancedProtection(context: Context): Boolean =
        try {
            context.getSystemService(AdvancedProtectionManager::class.java)?.isAdvancedProtectionEnabled == true
        } catch (e: SecurityException) {
            Logger.w(LOG_TAG_UI, "cannot ask for advanced protection: ${e.message}")
            false
        }

    suspend fun read(): State = withContext(Dispatchers.IO) {
        val map = Roads.read()
        val active = map.vpns.filter { isActive(it.id) }
        val rest = active.firstOrNull { it.takesRest }
        val used = rest ?: active.firstOrNull { it.apps.isNotEmpty() } ?: active.firstOrNull()
        State(
            map = map,
            blocking = blockingOf(if (persistentState.blocklistsOn) Blocklists.choices() else emptyList()),
            vpnFor = when {
                used == null -> VpnFor.NOTHING
                rest != null -> VpnFor.EVERYTHING
                else -> VpnFor.CHOSEN
            },
            vpn = (used ?: map.vpns.firstOrNull())?.id,
            movable = VpnServers.serviceOf((used ?: map.vpns.firstOrNull())?.id?.let(Roads::idOf)?.let(WireguardManager::getConfigById)) != null,
            stopOnDrop = used?.waits ?: persistentState.stopWhenVpnDrops,
            routerFilter = HomeDns.read(persistentState).enabled,
            blockedToday = if (persistentState.logsEnabled) dnsLogs.countBlockedDnsSince(midnight()) else null,
            extras = extras(active.count { it.id != used?.id })
        )
    }

    private fun isActive(road: String) = WireguardManager.isConfigActive(road)

    private fun midnight(): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** The strictest level whose lists are all on. Lists on top of a level do not make it less. */
    internal fun blockingOf(choices: List<Blocklists.Choice>): Blocking? {
        if (choices.isEmpty()) return Blocking.OFF
        val ids = choices.map { it.id }.toSet()
        return Blocking.entries.reversed().firstOrNull { it != Blocking.OFF && ids.containsAll(it.lists.keys) }
    }

    fun setBlocking(level: Blocking) {
        if (level == Blocking.OFF) {
            // keeps the lists, so that nothing chosen in the detailed view is lost
            Blocklists.setOn(false)
            return
        }
        Blocklists.setOn(true)
        val on = Blocklists.choices().map { it.id }.toSet()
        val ofOthers = Blocking.entries.flatMap { it.lists.keys }.toSet() - level.lists.keys
        (on intersect ofOthers).forEach { Blocklists.disable(it) }
        level.lists.filterKeys { it !in on }.forEach { (id, short) -> Blocklists.enable(id, short) }
    }

    /**
     * Uses [road] for nothing, for everything or for the chosen apps only. False when it cannot
     * be switched on, as when a VPN with the same key runs already.
     */
    suspend fun setVpnFor(what: VpnFor, road: String?): Boolean = uninterrupted {
        val all = WireguardManager.getAllMappings()
        if (what == VpnFor.NOTHING) {
            WireguardManager.setUses(all.filter { it.isActive }.associate { it.id to Use(active = false, catchAll = false, lockdown = false) })
            return@uninterrupted true
        }
        val id = road?.let(Roads::idOf) ?: return@uninterrupted false
        val chosen = all.find { it.id == id } ?: return@uninterrupted false
        // only one VPN can take everything that was not given a road; the others run on for those
        // that were given to them
        val busy = Roads.read().vpns.filter { it.apps.isNotEmpty() || it.sites.isNotEmpty() }.map { it.id }.toSet()
        val uses = all.filter { it.isActive && it.id != id && (it.isCatchAll || it.oneWireGuard) }
            .associate { it.id to Use(active = ID_WG_BASE + it.id in busy, catchAll = false, lockdown = it.isLockdown) }
        // asked before anything is switched off: a VPN that cannot start must not end the one that runs
        val leaving = uses.filterValues { !it.active }.keys
        if (!chosen.isActive && !WireguardManager.canEnableProxy(id, leaving)) return@uninterrupted false
        // what waited for the VPN it had goes on waiting for the new one
        val waited = all.any { it.isActive && (it.oneWireGuard || it.isLockdown && (it.id == id || it.isCatchAll)) }
        val stop = waited || !chosen.isActive && persistentState.stopWhenVpnDrops
        // all in one step, so that there is no moment without a VPN
        WireguardManager.setUses(uses + (id to Use(active = true, catchAll = what == VpnFor.EVERYTHING, lockdown = stop)))
        true
    }

    /** Sends what was not given a road over [road], which may be the open internet. */
    suspend fun moveRest(road: String): Boolean = uninterrupted {
        if (road != Roads.OUTSIDE) return@uninterrupted setVpnFor(VpnFor.EVERYTHING, road)
        WireguardManager.setUses(
            WireguardManager.getAllMappings().filter { it.isActive && (it.isCatchAll || it.oneWireGuard) }.associate {
                it.id to Use(active = true, catchAll = false, lockdown = it.isLockdown || (it.oneWireGuard && !it.isSplitProxy))
            }
        )
        true
    }

    /** Banks and the like, by parts of their package names; only used to suggest them. */
    internal fun dislikesVpns(packageName: String): Boolean {
        val parts = packageName.lowercase().split('.', '_')
        return parts.any { p -> p.endsWith("bank") || VPN_HATERS.any { p.startsWith(it) } }
    }

    suspend fun setStopOnDrop(stop: Boolean) = uninterrupted {
        persistentState.stopWhenVpnDrops = stop
        WireguardManager.setUses(
            WireguardManager.getAllMappings().filter { it.isActive }.associate {
                it.id to Use(active = true, catchAll = it.isCatchAll || it.oneWireGuard, lockdown = stop)
            }
        )
    }

    fun setRouterFilter(server: String?) {
        val old = HomeDns.read(persistentState)
        persistentState.homeDns = HomeDns.write(
            if (server == null) old.copy(enabled = false) else old.copy(enabled = true, server = old.server.ifEmpty { server })
        )
    }

    private suspend fun extras(otherVpns: Int): Int {
        val p = persistentState
        val names = domains.getAllCustomDomains().count { it.uid == UID_EVERYBODY && !isPlainRoute(it.status, it.proxyId) || it.uid != UID_EVERYBODY }
        val addresses = ips.getRulesCount()
        val apps = FirewallManager.getAppInfoSnapshot().values
            .filter { it.tombstoneTs <= 0L && it.packageName != BuildConfig.APPLICATION_ID }
            .filter { it.firewallStatus != FirewallManager.FirewallStatus.NONE.id || it.connectionStatus != FirewallManager.ConnectionStatus.ALLOW.id }
            .distinctBy { it.uid }.size
        val switches = listOf(
            p.getBlockHttpConnections(), p.getBlockMeteredConnections(), p.getUniversalLockdown(), p.getBlockNewlyInstalledApp(),
            p.getUdpBlocked(), p.getBlockUnknownConnections(), p.getBlockAppWhenBackground(), p.getBlockWhenDeviceLocked(),
            p.getDisallowDnsBypass(), p.wgGlobalLockdown, p.vpnOnlyApps.isNotEmpty(),
            appConfig.isCustomSocks5Enabled(), appConfig.isCustomHttpProxyEnabled(), appConfig.isOrbotProxyEnabled()
        ).count { it }
        val level = blockingOf(Blocklists.choices())?.lists?.keys.orEmpty()
        val lists = if (p.blocklistsOn) Blocklists.choices().count { it.id !in level } else 0
        return otherVpns + names + addresses + apps + switches + lists
    }

    /** A website that only has a road is shown in simple mode too. */
    private fun isPlainRoute(status: Int, route: String): Boolean =
        status == DomainRulesManager.Status.NONE.id &&
            AddressRoute.parse(route)?.let { it.mode != AddressRoute.Mode.AVOID } == true
}
