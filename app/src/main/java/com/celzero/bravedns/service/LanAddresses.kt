/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import inet.ipaddr.IPAddressString

/**
 * The addresses the tunnel has inside the phone: fixed ones, or those the user chose. A chosen one
 * that makes no sense counts as not chosen, as a tunnel that cannot start protects nobody.
 */
object LanAddresses {
    data class Address(val ip: String, val prefix: Int) {
        override fun toString() = "$ip/$prefix"

        fun withPort(port: Int) = if (':' in ip) "[$ip]:$port" else "$ip:$port"
    }

    // ConnectionTracer and RethinkLogAdapter know these too
    private val GATEWAY4 = Address("10.111.222.1", 24)
    private val ROUTER4 = Address("10.111.222.2", 32)
    private val DNS4 = Address("10.111.222.3", 32)

    // a randomly generated unique local prefix, RFC 4193
    private val GATEWAY6 = Address("fd66:f83a:c650::1", 120)
    private val DNS6 = Address("fd66:f83a:c650::3", 128)

    fun gateway4(p: PersistentState) = if (p.customLanIpMode) parse(p.customLanGatewayIpv4, GATEWAY4) else GATEWAY4

    fun gateway6(p: PersistentState) = if (p.customLanIpMode) parse(p.customLanGatewayIpv6, GATEWAY6) else GATEWAY6

    fun router4(p: PersistentState) = if (p.customLanIpMode) parse(p.customLanRouterIpv4, ROUTER4) else ROUTER4

    fun dns4(p: PersistentState) = if (p.customLanIpMode) parse(p.customLanDnsIpv4, DNS4) else DNS4

    fun dns6(p: PersistentState) = if (p.customLanIpMode) parse(p.customLanDnsIpv6, DNS6) else DNS6

    /** Reads "ip/prefix" or "ip" of the same family as [default], which stands in for the rest. */
    internal fun parse(spec: String, default: Address): Address {
        val host = spec.substringBefore('/').trim()
        val ip = if (host.isEmpty()) null else IPAddressString(host).address
        if (ip == null || ip.isMultiple || ip.isIPv6 != (':' in default.ip)) {
            Logger.w(LOG_TAG_VPN, "no address for the tunnel: $spec, using $default")
            return default
        }
        val prefix = spec.substringAfter('/', "").trim().toIntOrNull()?.takeIf { it in 1..ip.bitCount }
        return Address(ip.toCanonicalString(), prefix ?: default.prefix)
    }
}
