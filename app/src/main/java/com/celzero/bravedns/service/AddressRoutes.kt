/*
 * Copyright 2026 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import java.util.Locale

/**
 * Where traffic to one address (domain, wildcard, IP or subnet) must go.
 *
 * Stored in the proxyId column of CustomDomain / CustomIp. The domain trie and the ip tree both
 * reserve ':' ',' and '|', so tokens are joined with '+':
 *
 * - `direct`           always outside every tunnel
 * - `wg1`              only through wg1; blocked when wg1 cannot be used (the default)
 * - `wg1+wg2`          through wg1 or wg2; blocked when neither can be used
 * - `wg1+direct`       through wg1, or directly when wg1 is switched off
 * - `!wg1+wg2`         never through wg1 or wg2; otherwise as if there was no rule
 *
 * Unknown tokens are dropped, but a "via" route stays a "via" route even when that leaves it
 * without tunnels: it then blocks, so deleting a tunnel can never send its addresses elsewhere.
 */
data class AddressRoute(
    val mode: Mode,
    val tunnels: List<String> = emptyList(),
    val directIfDown: Boolean = false,
    // true when the rule applies to all apps rather than to a single one
    val universal: Boolean = false
) {
    enum class Mode {
        VIA,
        DIRECT,
        AVOID
    }

    fun encode(): String =
        when (mode) {
            Mode.DIRECT -> DIRECT
            Mode.AVOID -> if (tunnels.isEmpty()) "" else AVOID + tunnels.joinToString(SEP)
            Mode.VIA -> {
                val ids = tunnels.ifEmpty { listOf(REMOVED) }
                (if (directIfDown) ids + DIRECT else ids).joinToString(SEP)
            }
        }

    /** The same route once [tunnel] is deleted; null when nothing is left to enforce. */
    fun without(tunnel: String): AddressRoute? {
        val left = tunnels - tunnel
        return if (mode == Mode.AVOID && left.isEmpty()) null else copy(tunnels = left)
    }

    companion object {
        const val DIRECT = "direct"
        private const val AVOID = "!"
        private const val SEP = "+"
        private const val REMOVED = "removed"

        fun parse(spec: String?, universal: Boolean = false): AddressRoute? {
            val s = spec?.trim().orEmpty()
            if (s.isEmpty()) return null
            if (s == DIRECT) return AddressRoute(Mode.DIRECT, universal = universal)

            val avoid = s.startsWith(AVOID)
            val tokens = s.removePrefix(AVOID).split(SEP).map { it.trim() }
            val tunnels = tokens.filter(::isTunnel).distinct()
            if (avoid) {
                return if (tunnels.isEmpty()) null
                else AddressRoute(Mode.AVOID, tunnels, universal = universal)
            }
            return AddressRoute(Mode.VIA, tunnels, DIRECT in tokens, universal)
        }

        private fun isTunnel(id: String): Boolean =
            id.startsWith(ID_WG_BASE) && id.removePrefix(ID_WG_BASE).toIntOrNull() != null
    }
}

/** What to do with one connection or dns query that an address route applies to. */
sealed interface RouteDecision {
    /** Use exactly these proxies; nothing may be appended to them. */
    data class Use(val ids: List<String>) : RouteDecision

    data object Direct : RouteDecision

    data object Block : RouteDecision

    /** Carry on with the app's own proxies, leaving out [avoid]. */
    data class Default(val avoid: Set<String> = emptySet()) : RouteDecision
}

object AddressRoutes {

    /** Order: this app + domain, this app + ip, all apps + domain, all apps + ip. */
    fun forFlow(uid: Int, domains: String?, ip: String, port: Int): AddressRoute? =
        resolve(uid) { u -> domainSpec(u, domains).ifEmpty { IpRulesManager.getRoute(u, ip, port) } }

    /** Routes for a dns query, when only the name is known. */
    fun forDomain(uid: Int, domain: String?): AddressRoute? =
        resolve(uid) { u -> domainSpec(u, domain) }

    internal fun resolve(uid: Int, spec: (Int) -> String): AddressRoute? {
        if (uid != UID_EVERYBODY) {
            AddressRoute.parse(spec(uid))?.let { return it }
        }
        return AddressRoute.parse(spec(UID_EVERYBODY), universal = true)
    }

    /**
     * Several names may share one ip (cdns do this a lot) and, unless "Advanced DNS filtering"
     * is on, the engine then reports all of them. The first is its best guess. A tunnel set for
     * any of the others still wins over that guess: the worst case is then that a neighbour of
     * the address goes through the tunnel too, never that the address goes outside it.
     */
    private fun domainSpec(uid: Int, domains: String?): String {
        if (domains.isNullOrEmpty()) return ""
        val specs =
            domains.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .map { DomainRulesManager.getRoute(uid, it) }
        return pickSpec(specs)
    }

    internal fun pickSpec(specs: List<String>): String =
        specs.firstOrNull { AddressRoute.parse(it)?.mode == AddressRoute.Mode.VIA }
            ?: specs.firstOrNull().orEmpty()

    /**
     * The exact name first, then wildcards from the narrowest to the widest:
     * a.b.example.com -> *.b.example.com -> *.example.com -> *.com
     */
    internal fun domainCandidates(domain: String): List<String> {
        val d = domain.lowercase(Locale.ROOT).trimEnd('.')
        if (d.isEmpty()) return emptyList()
        val out = mutableListOf(d)
        var dot = d.indexOf('.')
        while (dot >= 0 && dot < d.length - 1) {
            out.add("*" + d.substring(dot))
            dot = d.indexOf('.', dot + 1)
        }
        return out
    }

    /**
     * @param usable whether a tunnel is switched on and allowed on the current network
     * @param globalLockdown nothing may leave outside a tunnel (connection-level kill switch)
     * @param strictApp this app may never leave outside a tunnel (app-level kill switch)
     */
    fun decide(
        route: AddressRoute?,
        globalLockdown: Boolean,
        strictApp: Boolean,
        usable: (String) -> Boolean
    ): RouteDecision {
        if (route == null) return RouteDecision.Default()
        // a rule for all apps must not open a hole in an app's own kill switch; a rule the user
        // made for that very app may
        val directAllowed = !globalLockdown && !(strictApp && route.universal)
        return when (route.mode) {
            AddressRoute.Mode.AVOID -> RouteDecision.Default(route.tunnels.toSet())
            AddressRoute.Mode.DIRECT ->
                when {
                    directAllowed -> RouteDecision.Direct
                    globalLockdown -> RouteDecision.Block
                    else -> RouteDecision.Default()
                }
            AddressRoute.Mode.VIA -> {
                val ids = route.tunnels.filter(usable)
                when {
                    ids.isNotEmpty() -> RouteDecision.Use(ids)
                    route.directIfDown && directAllowed -> RouteDecision.Direct
                    else -> RouteDecision.Block
                }
            }
        }
    }

    /** Rewrites every rule that names [tunnel]; must be called when that tunnel is deleted. */
    suspend fun onTunnelDeleted(tunnel: String) {
        DomainRulesManager.rewriteRoutes { AddressRoute.parse(it)?.rewriteWithout(tunnel) ?: it }
        IpRulesManager.rewriteRoutes { AddressRoute.parse(it)?.rewriteWithout(tunnel) ?: it }
    }

    private fun AddressRoute.rewriteWithout(tunnel: String): String =
        if (tunnel in tunnels) without(tunnel)?.encode().orEmpty() else encode()
}
