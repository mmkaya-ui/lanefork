/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.content.Context
import com.celzero.bravedns.R
import com.celzero.bravedns.database.EventSource
import com.celzero.bravedns.database.EventType
import com.celzero.bravedns.database.Severity
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.util.Constants.Companion.INVALID_UID
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import com.celzero.bravedns.util.Protocol
import com.celzero.firestack.backend.Backend
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.util.concurrent.TimeUnit

/**
 * Compares the way that each connection really took, as the engine reports it, with the ways that
 * the user's rules allow, and warns when they differ.
 *
 * [allowed] reads the rules a second time and does not use the code that routes, on purpose: a
 * fault there would otherwise be a fault here as well. It knows VPNs and "outside". Lookups of
 * names, and other proxies such as Orbot, are not compared.
 */
object RouteWatch : KoinComponent {
    /** What is known about a connection before it is sent anywhere. */
    data class Connection(
        val uid: Int, val protocol: Int, val names: List<String>, val ip: String, val port: Int, val guesses: List<String> = emptyList()
    )

    /** [went]: id of the [Road] it took. [allowed]: those it may take; none means that it had to wait. */
    data class Wrong(val at: Long, val app: String, val to: String, val went: String, val allowed: Set<String>)

    /** [since]: when the first one was compared, 0 before that. */
    data class State(val since: Long = 0L, val compared: Long = 0L, val wrong: List<Wrong> = emptyList())

    private class Awaited(val what: Connection, val allowed: Set<String>)

    private const val NOTE = 7109
    private const val KEEP = 20
    private val open: Cache<String, Awaited> = CacheBuilder.newBuilder().maximumSize(2_000).expireAfterWrite(5, TimeUnit.MINUTES).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val told = mutableSetOf<Pair<String, String>>()
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    /** Before it is decided where [what] goes. */
    suspend fun before(cid: String, what: Connection) {
        // this setting lets the engine choose the way
        if (get<PersistentState>().autoProxyEnabled) return
        open.put(cid, Awaited(what, allowed(what)))
    }

    /** Once the connection stands: [proxy] is the one that carries it. */
    fun after(cid: String, proxy: String) {
        val awaited = open.getIfPresent(cid) ?: return
        open.invalidate(cid)
        val road = roadOf(proxy) ?: return
        _state.update { it.copy(since = if (it.since == 0L) System.currentTimeMillis() else it.since, compared = it.compared + 1) }
        if (road in awaited.allowed) return
        scope.launch {
            // the user may have changed a rule in this very moment
            val now = allowed(awaited.what)
            if (road !in now) report(awaited.what, road, now)
        }
    }

    /** When the VPN stops. */
    fun clear() {
        open.invalidateAll()
        synchronized(told) { told.clear() }
        _state.value = State()
    }

    /** Null for what is no road: blocked, or a proxy that is not compared. */
    internal fun roadOf(proxy: String): String? = when {
        proxy == Backend.Exit || proxy == Backend.Base -> Roads.OUTSIDE
        WireguardManager.isWgProxyId(proxy) -> proxy
        else -> null
    }

    /** The ways that the rules allow, [Roads.OUTSIDE] among them if the open internet is one. */
    internal suspend fun allowed(c: Connection): Set<String> {
        val vpns = WireguardManager.getAllMappings()
        val mine = ProxyManager.getProxyIdsForApp(c.uid)
        val lockAll = get<PersistentState>().wgGlobalLockdown
        // nobody knows whose ping it is, so it counts as one of an app that has to wait
        val nobodys = c.uid == INVALID_UID && (c.protocol == Protocol.ICMP.protocolType || c.protocol == Protocol.ICMPV6.protocolType)
        val vpnOnly = AppKillSwitch.isOn(c.uid) ||
            nobodys && (AppKillSwitch.isUsed() || vpns.any { it.isLockdown && ProxyManager.isAnyAppSelected(it.road) })
        val held = lockAll || vpnOnly
        fun outsideIf(yes: Boolean) = if (yes) setOf(Roads.OUTSIDE) else emptySet()

        // 1. what the user said about this website or address
        val rule = AddressRoutes.forFlow(c.uid, c.names, c.ip, c.port, c.guesses)
        val mayLeave = !lockAll && !(vpnOnly && rule?.universal != false)
        when (rule?.mode) {
            AddressRoute.Mode.VIA -> {
                val works = vpns.any { it.isActive && it.road in rule.tunnels && !it.sometimes }
                return rule.tunnels.toSet() + outsideIf(rule.directIfDown && mayLeave && !works)
            }
            AddressRoute.Mode.DIRECT -> if (mayLeave) return outsideIf(true) else if (lockAll) return emptySet()
            // 2. what the user said about this app
            else -> if (FirewallManager.isAppExcludedFromProxy(c.uid)) return outsideIf(!held)
        }
        val never = if (rule?.mode == AddressRoute.Mode.AVOID) rule.tunnels.toSet() else emptySet()
        // 3. a VPN that takes everything
        val single = vpns.find { it.isActive && it.oneWireGuard }
        if (single != null) {
            if (single.road in never) return outsideIf(!held)
            return setOf(single.road) + outsideIf(single.isSplitProxy && !single.isLockdown && !held)
        }
        // 4. the VPNs of this app, then those for all others
        val own = vpns.filter { it.road in mine && it.road !in never }
        val ownRoads = own.map { it.road }.toSet()
        if (own.any { it.isLockdown } || vpnOnly && mine.isNotEmpty()) return ownRoads
        val rest = vpns.filter { it.isActive && it.isCatchAll && it.road !in never }
        return ownRoads + rest.map { it.road } + outsideIf(!held && rest.none { it.isLockdown && !it.sometimes })
    }

    private val WgConfigFilesImmutable.road get() = ID_WG_BASE + id

    /** Runs only on some networks, so the others may be without it. */
    private val WgConfigFilesImmutable.sometimes get() = useOnlyOnMetered || ssidEnabled

    private suspend fun report(c: Connection, road: String, allowed: Set<String>) {
        val context = get<Context>()
        val app = FirewallManager.getAppNameByUid(c.uid) ?: context.getString(R.string.mk_watch_unknown_app)
        val wrong = Wrong(System.currentTimeMillis(), app, c.names.firstOrNull() ?: c.ip, road, allowed)
        _state.update { it.copy(wrong = (listOf(wrong) + it.wrong).take(KEEP)) }
        Logger.e(LOG_TAG_VPN, "a connection took a way that no rule allows: $road, not $allowed")
        get<EventLogger>().log(EventType.VPN_ERROR, Severity.CRITICAL, "wrong way", EventSource.VPN, userAction = false, details = "${c.uid} to ${wrong.to}: $road, not $allowed")
        // one warning per app and way; the page lists them all
        if (synchronized(told) { told.add(app to road) }) {
            EngineWarning.notify(context, NOTE, context.getString(R.string.mk_watch_wrong), say(context, wrong))
        }
    }

    fun say(context: Context, w: Wrong): String {
        fun name(road: String) = if (road == Roads.OUTSIDE) context.getString(R.string.mk_outside) else Roads.nameOf(road)
        val should = if (w.allowed.isEmpty()) context.getString(R.string.mk_watch_wait) else w.allowed.joinToString(", ", transform = ::name)
        return context.getString(R.string.mk_watch_said, w.app, w.to, name(w.went), should)
    }
}
