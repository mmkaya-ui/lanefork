/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import com.celzero.bravedns.R
import com.celzero.bravedns.net.go.GoVpnAdapter
import com.celzero.bravedns.net.go.RemoteServiceConfig
import com.celzero.bravedns.ui.activity.GuestShareActivity
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.SecureRandom
import kotlin.coroutines.resume

/**
 * Shares one WireGuard tunnel with other devices, without root.
 *
 * Android never sends the traffic of its own hotspot through a VPN app. So this starts a
 * local-only hotspot, which has no internet at all, and a proxy on that network whose only way
 * out is the chosen tunnel. Whatever a guest does not send to the proxy goes nowhere, and so
 * does everything else once the tunnel is down.
 */
object GuestShare {
    private const val TAG = "GuestShare"
    private const val CHANNEL = "guest_share"
    private const val NOTIFICATION_ID = 29105
    private const val ADDRESS_TRIES = 24
    private const val ADDRESS_WAIT_MS = 250L
    private const val HOTSPOT_TIMEOUT_MS = 20_000L
    // no 0/O or 1/l/I, as these are typed by hand on the guest device
    private const val ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"

    data class Session(
        val proxyId: String,
        val vpnName: String,
        val ssid: String,
        val passphrase: String,
        val host: String,
        val httpPort: Int,
        val socksPort: Int,
        val userName: String,
        val password: String
    ) {
        // for logs: neither the wi-fi nor the proxy credentials
        override fun toString(): String = "Session($proxyId, $host, http=$httpPort, socks=$socksPort)"

        /** What phones read from a qr code to join a wi-fi network. */
        fun wifiQr(): String {
            val s = escapeQr(ssid)
            return if (passphrase.isEmpty()) "WIFI:T:nopass;S:$s;;" else "WIFI:T:WPA;S:$s;P:${escapeQr(passphrase)};;"
        }
    }

    sealed interface State {
        data object Off : State

        data object Starting : State

        data class On(val session: Session) : State

        data class Failed(@StringRes val reason: Int) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = mutableState.asStateFlow()

    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    /** Tunnels that are on, and whether names can be looked up inside them. */
    fun shareable(): List<Pair<WgTunnel, Boolean>> =
        WireguardManager.getActiveConfigs().map { c ->
            val dns = c.getInterface()?.dnsServers?.isNotEmpty() == true
            Pair(WgTunnel(ProxyManager.ID_WG_BASE + c.getId(), c.getName()), dns)
        }

    data class WgTunnel(val id: String, val name: String)

    fun start(context: Context, tunnel: WgTunnel) {
        if (!isSupported()) return
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                if (mutableState.value is State.On || mutableState.value is State.Starting) return@withLock
                mutableState.value = State.Starting
                val result =
                    try {
                        startLocked(app, tunnel)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logger.e(LOG_TAG_VPN, "$TAG err start: ${e.message}", e)
                        State.Failed(R.string.guest_err_proxy)
                    }
                if (result !is State.On) teardownLocked(app)
                mutableState.value = result
                if (result is State.On) notify(app, result.session)
            }
        }
    }

    fun stop(context: Context, @StringRes reason: Int? = null) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val wasOn = mutableState.value is State.On
                teardownLocked(app)
                if (wasOn) mutableState.value = if (reason == null) State.Off else State.Failed(reason)
                else if (reason == null) mutableState.value = State.Off
            }
        }
    }

    /**
     * The engine drops its proxies when the vpn restarts. Brings them back with the same address
     * and password, or stops sharing when that is not possible.
     */
    fun ensureRunning(context: Context) {
        if (mutableState.value !is State.On) return
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val session = (mutableState.value as? State.On)?.session ?: return@withLock
                if (VpnController.areGuestProxiesRunning()) return@withLock
                val again = startProxies(session)
                if (again == null) {
                    teardownLocked(app)
                    mutableState.value = State.Failed(R.string.guest_err_stopped)
                } else {
                    mutableState.value = State.On(again)
                    Logger.i(LOG_TAG_VPN, "$TAG proxies started again: $again")
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private suspend fun startLocked(context: Context, tunnel: WgTunnel): State {
        if (!VpnController.hasTunnel() || shareable().none { it.first.id == tunnel.id && it.second }) {
            return State.Failed(R.string.guest_err_vpn_off)
        }
        val before = localIpv4()
        val r =
            try {
                startHotspot(context)
            } catch (e: SecurityException) {
                Logger.w(LOG_TAG_VPN, "$TAG hotspot, permission missing: ${e.message}")
                return State.Failed(R.string.guest_err_permission)
            } ?: return State.Failed(R.string.guest_err_wifi)
        reservation = r
        val (ssid, passphrase) = credentials(r)
        val host = awaitHotspotAddress(before) ?: return State.Failed(R.string.guest_err_wifi)
        val session =
            startProxies(
                Session(tunnel.id, tunnel.name, ssid, passphrase, host.hostAddress.orEmpty(), 0, 0, random(6), random(12))
            ) ?: return State.Failed(R.string.guest_err_proxy)
        Logger.i(LOG_TAG_VPN, "$TAG started: $session")
        return State.On(session)
    }

    private suspend fun startProxies(s: Session): Session? {
        val http =
            VpnController.startGuestProxy(GoVpnAdapter.RemoteServiceType.HTTP, RemoteServiceConfig(s.httpPort, s.userName, s.password), s.host, s.proxyId)
        val socks =
            VpnController.startGuestProxy(GoVpnAdapter.RemoteServiceType.SOCKS5, RemoteServiceConfig(s.socksPort, s.userName, s.password), s.host, s.proxyId)
        if (http == null || socks == null) return null
        return s.copy(httpPort = http, socksPort = socks)
    }

    private suspend fun teardownLocked(context: Context) {
        VpnController.stopGuestProxies()
        val r = reservation
        reservation = null
        if (r != null && isSupported()) {
            try {
                r.close()
            } catch (e: Exception) {
                Logger.w(LOG_TAG_VPN, "$TAG err closing hotspot: ${e.message}")
            }
        }
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    // permissions are asked for in GuestShareActivity; without them this throws SecurityException
    @SuppressLint("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.O)
    private suspend fun startHotspot(context: Context): WifiManager.LocalOnlyHotspotReservation? {
        val wifi = context.getSystemService(WifiManager::class.java) ?: return null
        return withTimeoutOrNull(HOTSPOT_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val callback =
                        object : WifiManager.LocalOnlyHotspotCallback() {
                            override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                                // a start that comes in after the timeout has no owner
                                if (cont.isActive) cont.resume(r) else r.close()
                            }

                            override fun onFailed(reason: Int) {
                                Logger.w(LOG_TAG_VPN, "$TAG hotspot failed: $reason")
                                if (cont.isActive) cont.resume(null)
                            }

                            override fun onStopped() {
                                Logger.i(LOG_TAG_VPN, "$TAG hotspot stopped by the system")
                                stop(context, R.string.guest_err_stopped)
                            }
                        }
                    wifi.startLocalOnlyHotspot(callback, Handler(Looper.getMainLooper()))
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Suppress("DEPRECATION")
    private fun credentials(r: WifiManager.LocalOnlyHotspotReservation): Pair<String, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val c = r.softApConfiguration
            return Pair(c.ssid.orEmpty().removeSurrounding("\""), c.passphrase.orEmpty())
        }
        val c: WifiConfiguration? = r.wifiConfiguration
        return Pair(c?.SSID.orEmpty().removeSurrounding("\""), c?.preSharedKey.orEmpty().removeSurrounding("\""))
    }

    // android does not tell apps the address of the hotspot, so look for the one that is new
    private suspend fun awaitHotspotAddress(before: Map<String, Set<InetAddress>>): InetAddress? {
        repeat(ADDRESS_TRIES) {
            newAddress(before, localIpv4())?.let { return it }
            delay(ADDRESS_WAIT_MS)
        }
        Logger.w(LOG_TAG_VPN, "$TAG no address found for the hotspot")
        return null
    }

    internal fun newAddress(before: Map<String, Set<InetAddress>>, now: Map<String, Set<InetAddress>>): InetAddress? =
        now.entries.firstNotNullOfOrNull { (name, addrs) -> addrs.firstOrNull { it !in before[name].orEmpty() } }

    private fun localIpv4(): Map<String, Set<InetAddress>> =
        try {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !isWan(it.name) }
                .associate { i -> i.name to i.inetAddresses.asSequence().filter { it is Inet4Address && it.isSiteLocalAddress }.toSet() }
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err listing interfaces: ${e.message}")
            emptyMap()
        }

    // vpn and mobile data interfaces also have private addresses
    private fun isWan(name: String): Boolean =
        listOf("tun", "rmnet", "ccmni", "v4-", "ppp").any { name.startsWith(it) }

    /** Guests sit on the phone's own hotspot, so nobody outside of a local network may connect. */
    internal fun isAllowedPeer(ip: String): Boolean {
        val cleaned = ip.trim().removeSurrounding("[", "]").substringBefore('%')
        // literals only: a name would cause a dns lookup
        if (cleaned.isEmpty() || !cleaned.all { it.isDigit() || it in "abcdefABCDEF.:" }) return false
        val a = runCatching { InetAddress.getByName(cleaned) }.getOrNull() ?: return false
        if (a.isAnyLocalAddress) return false
        val b = a.address
        val b0 = b[0].toInt() and 0xff
        val sharedV4 = b.size == 4 && b0 == 100 && (b[1].toInt() and 0xc0) == 0x40
        val uniqueLocalV6 = b.size == 16 && (b0 and 0xfe) == 0xfc
        return a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || sharedV4 || uniqueLocalV6
    }

    private fun random(n: Int): String {
        val r = SecureRandom()
        return String(CharArray(n) { ALPHABET[r.nextInt(ALPHABET.length)] })
    }

    internal fun escapeQr(s: String): String = s.replace(Regex("([\\\\;,:\"])"), "\\\\$1")

    private fun notify(context: Context, s: Session) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (isSupported()) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.guest_title), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open =
            PendingIntent.getActivity(
                context, 0, Intent(context, GuestShareActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        val n =
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_icon)
                .setContentTitle(context.getString(R.string.guest_title))
                .setContentText(context.getString(R.string.guest_notification, s.ssid, s.vpnName))
                .setContentIntent(open)
                .setOngoing(true)
                .build()
        try {
            nm.notify(NOTIFICATION_ID, n)
        } catch (e: SecurityException) {
            Logger.i(LOG_TAG_VPN, "$TAG notifications are not allowed: ${e.message}")
        }
    }
}
