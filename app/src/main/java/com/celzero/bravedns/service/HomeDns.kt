/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_DNS
import com.celzero.firestack.backend.Backend
import inet.ipaddr.HostName
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Uses the DNS server at home, for example the filtering one of a router: directly while the phone
 * is on the home Wi-Fi, and through a WireGuard VPN that leads home while it is elsewhere. In every
 * other case, and while that server does not answer, the usual DNS server is used.
 */
object HomeDns {
    /** The engine's name for this server. */
    const val ID = "HomeDns"

    private const val TAG = "HomeDns"
    private const val DNS_PORT = 53
    private const val MAX_FAILURES = 2
    private val REST_MS = TimeUnit.MINUTES.toMillis(1)

    /**
     * [wifiNames]: the home networks; if empty, home is where the router or the DNS server that a
     * network gives out has the address of [server], which needs no location permission.
     * [vpnId]: the WireGuard VPN that leads home, or [NO_VPN].
     * [strict]: never use another server at home, even if that means that nothing loads.
     */
    data class Settings(
        val enabled: Boolean = false,
        val server: String = "",
        val wifiNames: List<String> = emptyList(),
        val vpnId: Int = NO_VPN,
        val strict: Boolean = false
    )

    const val NO_VPN = -1

    // addresses of the routers and dns servers of the networks in use, other than mobile ones
    @Volatile private var nearby: Set<String> = emptySet()
    @Volatile private var failures = 0
    @Volatile private var restUntil = 0L

    // the settings are read for each lookup, so keep them parsed
    @Volatile private var parsed: Pair<String, Settings>? = null

    fun read(persistentState: PersistentState): Settings = read(persistentState.homeDns)

    internal fun read(json: String): Settings {
        parsed?.let { if (it.first == json) return it.second }
        val s = parse(json)
        parsed = json to s
        return s
    }

    private fun parse(json: String): Settings {
        if (json.isBlank()) return Settings()
        return try {
            val o = JSONObject(json)
            val names = o.optJSONArray("wifi") ?: JSONArray()
            val server = parseServer(o.optString("server"))
            Settings(
                enabled = o.optBoolean("enabled") && server != null,
                server = server.orEmpty(),
                // without names, home is known by the address of its router
                wifiNames = if (BuildConfig.WIFI_NAMES) (0 until names.length()).map { names.getString(it) } else emptyList(),
                vpnId = o.optInt("vpn", NO_VPN),
                strict = o.optBoolean("strict")
            )
        } catch (e: JSONException) {
            Logger.e(LOG_TAG_DNS, "$TAG cannot read settings: ${e.message}", e)
            Settings()
        }
    }

    fun write(s: Settings): String =
        JSONObject()
            .put("enabled", s.enabled)
            .put("server", s.server)
            .put("wifi", JSONArray(s.wifiNames))
            .put("vpn", s.vpnId)
            .put("strict", s.strict)
            .toString()

    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}(:\d+)?""")

    /** "192.168.8.1", "192.168.8.1:5353" or an IPv6 address, as "address:port"; null if it is none. */
    fun parseServer(text: String): String? {
        // the parser also takes "" for this phone and "192.168.8" for 192.168.0.8
        if (!text.contains('[') && text.count { it == ':' } < 2 && !IPV4.matches(text.trim())) return null
        val host = runCatching { HostName(text.trim()).apply { validate() } }.getOrNull() ?: return null
        val address = host.asAddress() ?: return null
        if (address.isMultiple || address.isZero || address.isLoopback || address.isMulticast) return null
        val ip = address.toInetAddress().hostAddress ?: return null
        val port = host.port ?: DNS_PORT
        if (port !in 1..65535) return null
        return if (ip.contains(':')) "[$ip]:$port" else "$ip:$port"
    }

    fun onNetworks(networks: ConnectionMonitor.UnderlyingNetworks?) {
        val near = HashSet<String>()
        if (networks != null && !networks.isActiveNetworkCellular) {
            (networks.ipv4Net + networks.ipv6Net).distinctBy { it.network }.forEach { n ->
                val link = n.linkProperties ?: return@forEach
                if (n.capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return@forEach
                link.dnsServers.forEach { near.add(plain(it)) }
                link.routes.forEach { r -> if (r.isDefaultRoute) r.gateway?.let { near.add(plain(it)) } }
            }
        }
        setNearby(near)
    }

    internal fun setNearby(addresses: Set<String>) {
        if (addresses == nearby) return
        nearby = addresses
        // another network, so what failed before says nothing
        failures = 0
        restUntil = 0L
    }

    private fun plain(a: InetAddress) = a.hostAddress.orEmpty().substringBefore('%')

    private fun ipOf(server: String) = server.substringBeforeLast(':').removeSurrounding("[", "]")

    fun isAtHome(s: Settings, ssid: String?, onMobileData: Boolean): Boolean {
        if (onMobileData) return false
        if (s.wifiNames.isEmpty()) return ipOf(s.server) in nearby
        return ssid != null && s.wifiNames.any { it.equals(ssid, ignoreCase = true) }
    }

    /**
     * Where to send a lookup that would otherwise go to the usual server: null for no change, else
     * [Backend.Base] for directly, or the id of the VPN. [proxyIds] is how the asking app's lookups
     * leave the phone. Those that go through a VPN stay there, as the home server would otherwise
     * learn about traffic that is meant to be hidden, unless it is the VPN that leads home.
     */
    fun route(s: Settings, proxyIds: String, ssid: String?, onMobileData: Boolean, isUsable: (Int) -> Boolean): String? {
        if (!s.enabled) return null
        if (!s.strict && SystemClock.elapsedRealtime() < restUntil) return null
        val ids = proxyIds.split(',')
        val home = if (s.vpnId == NO_VPN) null else ProxyManager.ID_WG_BASE + s.vpnId
        if (home != null && ids.first() == home) return home
        if (ids != listOf(Backend.Base)) return null
        if (isAtHome(s, ssid, onMobileData)) return Backend.Base
        return home?.takeIf { isUsable(s.vpnId) }
    }

    /** Leaves the home server alone for a while after it failed to answer, say as it restarts. */
    fun onAnswer(answered: Boolean) {
        if (answered) {
            failures = 0
            return
        }
        if (++failures < MAX_FAILURES) return
        failures = 0
        restUntil = SystemClock.elapsedRealtime() + REST_MS
        Logger.w(LOG_TAG_DNS, "$TAG no answer, using the usual server for a minute")
    }

    fun isResting(): Boolean = SystemClock.elapsedRealtime() < restUntil

    /** The router of the Wi-Fi or cable network in use, which at many homes is also the DNS server. */
    fun findRouter(context: Context): String? {
        val network = homeNetwork(context) ?: return null
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return cm.getLinkProperties(network)?.routes?.firstNotNullOfOrNull { r ->
            r.gateway?.takeIf { r.isDefaultRoute && it is Inet4Address }?.let(::plain)
        }
    }

    @Suppress("DEPRECATION") // the active network is this app's own vpn
    private fun homeNetwork(context: Context): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return cm.allNetworks.firstOrNull { n ->
            val c = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
            !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }
    }

    /** Asks [server] for a name directly, and returns how many milliseconds that took, or null. */
    fun test(context: Context, server: String): Long? {
        val port = server.substringAfterLast(':').toInt()
        return try {
            DatagramSocket().use { socket ->
                homeNetwork(context)?.bindSocket(socket)
                socket.soTimeout = TEST_TIMEOUT_MS
                socket.connect(InetSocketAddress(InetAddress.getByName(ipOf(server)), port))
                val began = SystemClock.elapsedRealtime()
                socket.send(DatagramPacket(TEST_QUERY, TEST_QUERY.size))
                val answer = DatagramPacket(ByteArray(1500), 1500)
                socket.receive(answer)
                val ok = answer.length >= 12 && answer.data[0] == TEST_QUERY[0] && answer.data[1] == TEST_QUERY[1]
                if (ok) SystemClock.elapsedRealtime() - began else null
            }
        } catch (e: IOException) {
            Logger.i(LOG_TAG_DNS, "$TAG test failed: ${e.message}")
            null
        } catch (e: SecurityException) {
            Logger.i(LOG_TAG_DNS, "$TAG test not allowed: ${e.message}")
            null
        }
    }

    private const val TEST_TIMEOUT_MS = 3000

    // the address of example.com
    internal val TEST_QUERY =
        byteArrayOf(0x52, 0x4d, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 7) + "example".toByteArray() +
            byteArrayOf(3) + "com".toByteArray() + byteArrayOf(0, 0, 1, 0, 1)
}
