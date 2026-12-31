// Changed for Lanefork in 2026, see NOTICE.
/*
 * Copyright 2021 RethinkDNS and its authors
 * Copyright 2019 Jigsaw Operations LLC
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
package com.celzero.bravedns.net.go

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.res.Resources
import android.net.VpnService.NOTIFICATION_SERVICE
import android.os.SystemClock.elapsedRealtime
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.data.AppConfig.Companion.BOOTSTRAP_DNS_IF_NET_DNS_EMPTY
import com.celzero.bravedns.data.AppConfig.Companion.DOH_INDEX
import com.celzero.bravedns.data.AppConfig.Companion.DOT_INDEX
import com.celzero.bravedns.data.AppConfig.TunnelOptions
import com.celzero.bravedns.database.ConnectionTrackerRepository
import com.celzero.bravedns.database.DnsCryptRelayEndpoint
import com.celzero.bravedns.database.DoHEndpoint
import com.celzero.bravedns.database.DoTEndpoint
import com.celzero.bravedns.database.EventSource
import com.celzero.bravedns.database.EventType
import com.celzero.bravedns.database.ProxyEndpoint
import com.celzero.bravedns.database.Severity
import com.celzero.bravedns.database.SmartDnsMode
import com.celzero.bravedns.net.doh.Transaction
import com.celzero.bravedns.service.BraveVPNService
import com.celzero.bravedns.service.BraveVPNService.Companion.NW_ENGINE_NOTIFICATION_ID
import com.celzero.bravedns.service.BraveVPNService.Companion.PROXY_FAILURE_NOTIFICATION_ID
import com.celzero.bravedns.service.EventLogger
import com.celzero.bravedns.service.GlobalProxyHandler
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.ProxyAutomationEvaluator
import com.celzero.bravedns.service.ProxyManager
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.ui.activity.AntiCensorshipActivity
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Constants.Companion.UNSPECIFIED_IP_IPV4
import com.celzero.bravedns.util.Constants.Companion.UNSPECIFIED_IP_IPV6
import com.celzero.bravedns.util.CustomProxyHelper
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_PROXY
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import com.celzero.bravedns.util.OrbotHelper
import com.celzero.bravedns.util.ODoHUrlValidator
import com.celzero.bravedns.util.UIUtils.getAccentColor
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.isAtleastO
import com.celzero.bravedns.util.Utilities.isAtleastS
import com.celzero.bravedns.util.Utilities.showToastUiCentered
import com.celzero.bravedns.util.notifySafely
import com.celzero.bravedns.wireguard.Config
import com.celzero.bravedns.wireguard.WgHopManager
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.Client
import com.celzero.firestack.backend.DNSResolver
import com.celzero.firestack.backend.DNSTransport
import com.celzero.firestack.backend.GoMetrics
import com.celzero.firestack.backend.NetStat
import com.celzero.firestack.backend.Proxies
import com.celzero.firestack.backend.Proxy
import com.celzero.firestack.backend.RouterStats
import com.celzero.firestack.backend.Server
import com.celzero.firestack.backend.Services
import com.celzero.firestack.intra.Controller
import com.celzero.firestack.intra.DefaultDNS
import com.celzero.firestack.intra.Intra
import com.celzero.firestack.intra.Tunnel
import com.celzero.firestack.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

/**
 * This is a VpnAdapter that captures all traffic and routes it through a go-tun2socks instance with
 * custom logic for Intra.
 */
class GoVpnAdapter : KoinComponent {
    private val persistentState by inject<PersistentState>()
    private val appConfig by inject<AppConfig>()
    private val connTrackerDb by inject<ConnectionTrackerRepository>()
    private val eventLogger by inject<EventLogger>()

    // The Intra session object from go-tun2socks.  Initially null.
    private var tunnel: Tunnel
    private var context: Context
    private var externalScope: CoroutineScope
    private val customProxyMutex: Mutex = Mutex()
    private val remoteServiceMutex: Mutex = Mutex()

    // Nullable so Objenesis-based unit tests that bypass constructor initialization remain safe.
    private var proxyFailureNotifState: ConcurrentHashMap<String, Pair<String, Long>>? =
        ConcurrentHashMap()

    private fun failureNotifState(): ConcurrentHashMap<String, Pair<String, Long>> =
        proxyFailureNotifState ?: ConcurrentHashMap<String, Pair<String, Long>>().also {
            proxyFailureNotifState = it
        }
    @Volatile
    var lastTunnelError: String? = null
        private set

    constructor(
        context: Context,
        externalScope: CoroutineScope,
        tunFd: Long,
        ifaceAddresses: String,
        mtu: Int,
        nwMtu: Int,
        opts: TunnelOptions
    ) : this(context, externalScope, ifaceAddresses, mtu, nwMtu, opts, { tunFd })

    constructor(
        context: Context,
        externalScope: CoroutineScope,
        ifaceAddresses: String,
        mtu: Int,
        nwMtu: Int,
        opts: TunnelOptions,
        takeTunFd: () -> Long
    ) {
        this.context = context
        this.externalScope = externalScope
        val defaultDns = newDefaultTransport(appConfig.getDefaultDns())
        val tunFd = takeTunFd()
        Logger.i(LOG_TAG_VPN, "$TAG connect tunnel with new params")
        tunnel =
            Intra.connect(
                tunFd,
                nwMtu.toLong(),
                mtu.toLong(),
                ifaceAddresses,
                opts.fakeDns,
                defaultDns,
                opts.bridge
            ) // may throw exception
        setTunMode(opts, cause = "init", logSuccess = false)
        logEvent(
            Severity.LOW,
            "tunnel connected",
            "fd=$tunFd, mtu=$mtu, nwMtu=$nwMtu, ifaddr=$ifaceAddresses, dupTunFd=$lastDupTunFd, dnsMode=${opts.tunDnsMode}, fwMode=${opts.tunFirewallMode}, proxyMode=${opts.tunProxyMode}, ptMode=${opts.ptMode}, defaultDns=${appConfig.getDefaultDns()}",
            type = EventType.TUN_ESTABLISHED
        )
    }

    suspend fun initResolverProxiesPcap(
        opts: TunnelOptions,
        cause: String = "init",
        logSummary: Boolean = true
    ) {
        Logger.verbose(LOG_TAG_VPN) { "$TAG initResolverProxiesPcap ($cause)" }
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip init resolver proxies ($cause)")
            return
        }

        // setTcpProxyIfNeeded()
        // no need to add default in init as it is already added in connect
        // addDefaultTransport(appConfig.getDefaultDns())
        // TODO: ideally the values required for transport, alg and rdns should be set in the
        // opts itself.
        setPlusStrategy()
        addTransport(cause)
        setWireguardTunnelModeIfNeeded()
        setCustomProxy(opts.tunProxyMode)
        setPcapMode(appConfig.getPcapFilePath())
        setDnsAlg(cause)
        notifyLoopback()
        setDialStrategy()
        setTransparency()
        undelegatedDomains()
        setExperimentalWireGuardSettings()
        setAutoDialsParallel()
        setAutoMode()
        setFloodWgMode()
        onLowMemory()
        enableWgSearchDomains()
        // Plus do not throw exception if the dns is not added, so check the status for client err
        val plusDnsStatus = getDnsStatus(Backend.Plus)
        if (plusDnsStatus == null || plusDnsStatus == Transaction.Status.CLIENT_ERROR.id) {
            addMultipleDnsAsPlus(cause)
        }
        if (logSummary) {
            logEvent(
                Severity.LOW,
                "tunnel init resolvers/proxies",
                "cause=$cause, dnsType=${appConfig.getDnsType()}, proxyMode=${opts.tunProxyMode}"
            )
        }
        Logger.verbose(LOG_TAG_VPN) { "$TAG initResolverProxiesPcap done ($cause)" }
    }

    suspend fun setPcapMode(pcapFilePath: String) {
        Logger.verbose(LOG_TAG_VPN) { "$TAG setPcapMode" }
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip set pcap mode")
            logEvent(
                Severity.CRITICAL,
                "set pcap mode error",
                "no tunnel connected, cannot set pcap mode"
            )
            return
        }

        // validate pcap file path before setting
        if (pcapFilePath.isNotEmpty() && pcapFilePath != "0") {
            val file = File(pcapFilePath)
            if (!file.exists() || !file.canWrite()) {
                Logger.e(LOG_TAG_VPN, "$TAG invalid pcap file path, file does not exist or not writable: $pcapFilePath")
                return
            }
        }

        try {
            Logger.i(LOG_TAG_VPN, "$TAG set pcap mode: $pcapFilePath")
            tunnel.setPcap(pcapFilePath)
            logEvent(
                Severity.LOW,
                "set pcap mode",
                "pcap mode set with file path: $pcapFilePath"
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err setting pcap($pcapFilePath): ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "set pcap mode error",
                "error setting pcap mode with file path: $pcapFilePath, reason: ${e.message}"
            )
        }
        Logger.verbose(LOG_TAG_VPN) { "$TAG setPcapMode done" }
    }

    /*
    // commented as the setCrashFd is not working as expected, need to revisit
    private suspend fun setCrashFd() {
        Logger.verbose(LOG_TAG_VPN) { "GoVpnAdapter setCrashFd" }
        val crashFd = EnhancedBugReport.getFileToWrite(context)
        if (crashFd != null) {
            val set = Intra.setCrashFd(crashFd.absolutePath)
            Logger.i(LOG_TAG_VPN, "set crash fd: $crashFd, set? $set")
        } else {
            Logger.w(LOG_TAG_VPN, "crash fd is null, cannot set")
        }
    }*/

    suspend fun addTransport(cause: String = "unknown") {
        Logger.verbose(LOG_TAG_VPN) { "$TAG addTransport ($cause)" }
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip add transport ($cause)")
            return
        }

        val dnsType = appConfig.getDnsType()
        when (dnsType) {
            AppConfig.DnsType.DOH -> {
                addDohTransport(Backend.Preferred, cause)
            }

            AppConfig.DnsType.DOT -> {
                addDotTransport(Backend.Preferred, cause)
            }

            AppConfig.DnsType.ODOH -> {
                addOdohTransport(Backend.Preferred, cause)
            }

            AppConfig.DnsType.DNSCRYPT -> {
                addDnscryptTransport(Backend.Preferred, cause)
            }

            AppConfig.DnsType.DNS_PROXY -> {
                addDnsProxyTransport(Backend.Preferred, cause)
            }

            AppConfig.DnsType.SYSTEM_DNS -> {
                // no-op; system dns propagated by ConnectionMonitor
            }

            AppConfig.DnsType.SMART_DNS -> {
                addMultipleDnsAsPlus(cause)
            }

        }

        updateHomeDns(cause)
        Logger.verbose(LOG_TAG_VPN) { "$TAG addTransport done ($cause, $dnsType)" }
    }

    /**
     * For when the phone has moved to another network. The engine keeps its connection to an encrypted dns server
     * open. The one made on the old network gets no answers any more, and the engine waits for 20 seconds before
     * it opens another; no name is found until then. Adding the server again makes it open one at once.
     */
    suspend fun renewDnsConnections(cause: String) {
        when (appConfig.getDnsType()) {
            AppConfig.DnsType.DOH, AppConfig.DnsType.DOT, AppConfig.DnsType.ODOH, AppConfig.DnsType.SMART_DNS -> addTransport(cause)
            // these do not keep one open
            AppConfig.DnsType.DNSCRYPT, AppConfig.DnsType.DNS_PROXY, AppConfig.DnsType.SYSTEM_DNS -> {}
        }
    }

    /** Tells the engine about the dns server at home, next to the usual one. */
    suspend fun updateHomeDns(cause: String) {
        if (!tunnel.isConnected) return
        val home = HomeDns.read(persistentState)
        if (!home.enabled) {
            if (homeDnsAdded) removeResolver(HomeDns.ID)
            homeDnsAdded = false
            return
        }
        try {
            Intra.addDNSProxy(tunnel, HomeDns.ID, home.server)
            homeDnsAdded = true
            Logger.i(LOG_TAG_VPN, "$TAG home dns: ${home.server} ($cause)")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG cannot add home dns ${home.server} ($cause): ${e.message}", e)
        }
    }

    @Volatile private var homeDnsAdded = false

    private suspend fun fallbackToQuad9() {
        // this should never happen, but as a safeguard, fall back to quad9 to prevent silent
        // failures. case: on a OnePlus device where the database contained values, but none of the
        // transport types were selected, causing vpnAdapter to skip setting any preferred transport.
        Logger.w(LOG_TAG_VPN, "$TAG no dns is selected, fall back to quad9")
        // this will in-turn update the ui and call the adapter to update the transport
        if (!appConfig.selectQuad9()) {
            Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: fallback; no quad9 endpoint, cannot add transport")
            showDnsFailureToast("")
        }
    }

    private suspend fun removeResolver(id: String): Boolean {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip remove resolver $id")
            return false
        }
        return try {
            val res = getResolver()?.remove(id) ?: false
            logEvent(
                Severity.LOW,
                "resolver removed? $res",
                "removed $id from tun? $res"
            )
            res
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err remove resolver $id: ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "error removing resolver",
                "Error removing resolver $id: ${e.message}"
            )
            false
        }
    }

    internal fun resolveDohUrlAndIps(doh: DoHEndpoint): Pair<String, String> {
        val customIps = doh.dohIp
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.joinToString(",")
            .orEmpty()
        val ips = customIps.ifEmpty { getIpString(context, doh.dohURL) }
        val url = if (!doh.isSecure) {
            Logger.debug(LOG_TAG_VPN) { "$TAG changing url from https to http for ${doh.dohURL}" }
            doh.dohURL.replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "http://")
        } else {
            doh.dohURL
        }
        return url to ips
    }

    internal fun resolveDotUrlAndIps(dot: DoTEndpoint): Pair<String, String> {
        val stripped = dot.url.trim().replaceFirst(Regex("^tls://", RegexOption.IGNORE_CASE), "")
        val ips = getIpString(context, stripped)
        val bracketed = if (!stripped.startsWith("[") && stripped.count { it == ':' } >= 2) {
            "[$stripped]"
        } else {
            stripped
        }
        val url = if (dot.isSecure) {
            Logger.debug(LOG_TAG_VPN) { "$TAG adding tls to url for $stripped" }
            "tls://$bracketed"
        } else {
            stripped
        }
        return url to ips
    }

    private suspend fun addDohTransport(id: String, cause: String = "unknown") {
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDohTransport" }
        var url: String? = null
        try {
            val doh = appConfig.getDOHDetails()
            if (doh == null || doh.dohURL.isEmpty()) {
                Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: doh url is empty, cannot add transport")
                fallbackToQuad9()
                return
            }
            val (resolvedUrl, ips) = resolveDohUrlAndIps(doh)
            url = resolvedUrl
            // add replaces the existing transport with the same id if successful
            // so no need to remove the transport before adding
            Intra.addDoHTransport(tunnel, id, url, ips)
            Logger.i(LOG_TAG_VPN, "$TAG new doh: $id (${doh.dohName}), url: $url, ips: $ips")
            logEvent(
                Severity.LOW,
                "doh transport added",
                "cause=$cause, id: $id, url: $url, ips: $ips",
                type = EventType.DNS_SERVER_CHANGE
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: doh failure, url: $url", e)
            removeResolver(id)
            showDnsFailureNotification(context.getString(R.string.other_dns_list_tab1), e.message ?: context.getString(R.string.system_dns_connection_failure))
            showDnsFailureToast(url.orEmpty())
            logEvent(
                Severity.HIGH,
                "doh transport error",
                "cause=$cause, error adding doh transport for url: $url, reason: ${e.message}",
                type = EventType.DNS_FAIL
            )
        }
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDohTransport done" }
    }

    private suspend fun addDotTransport(id: String, cause: String = "unknown") {
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDotTransport, id: $id" }
        var url: String? = null
        try {
            val dot = appConfig.getDOTDetails()
            if (dot == null || dot.url.isEmpty()) {
                Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: dot url is empty, cannot add transport")
                fallbackToQuad9()
                return
            }
            val (resolvedUrl, ips) = resolveDotUrlAndIps(dot)
            url = resolvedUrl
            // add replaces the existing transport with the same id if successful
            // so no need to remove the transport before adding
            Intra.addDoTTransport(tunnel, id, url, ips)
            Logger.i(LOG_TAG_VPN, "$TAG new dot: $id (${dot.name}), url: $url, ips: $ips")
            logEvent(
                Severity.LOW,
                "dot transport added",
                "cause=$cause, id: $id, url: $url, ips: $ips",
                type = EventType.DNS_SERVER_CHANGE
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: dot failure, url: $url", e)
            removeResolver(id)
            showDnsFailureNotification(context.getString(R.string.lbl_dot), e.message ?: context.getString(R.string.system_dns_connection_failure))
            showDnsFailureToast(url.orEmpty())
            logEvent(
                Severity.HIGH,
                "dot transport error",
                "cause=$cause, error adding dot transport for url: $url, reason: ${e.message}",
                type = EventType.DNS_FAIL
            )
        }
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDotTransport done" }
    }

    private suspend fun addOdohTransport(id: String, cause: String = "unknown") {
        Logger.verbose(LOG_TAG_VPN) { "$TAG addOdohTransport, id: $id" }
        var resolver: String? = null
        try {
            val odoh = appConfig.getODoHDetails()
            if (odoh == null || odoh.resolver.isEmpty()) {
                Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: odoh resolver is empty, cannot add transport")
                fallbackToQuad9()
                return
            }
            val proxy = ODoHUrlValidator.normalizeToHttps(odoh.proxy)
            resolver = odoh.resolver
            if (proxy.isNotEmpty() && !ODoHUrlValidator.isValidHttpsProxyUrl(proxy)) {
                throw IllegalArgumentException("Invalid ODoH proxy URL")
            }
            val proxyIps = ""
            // add replaces the existing transport with the same id if successful
            // so no need to remove the transport before adding
            Intra.addODoHTransport(tunnel, id, proxy, resolver, proxyIps)
            Logger.i(LOG_TAG_VPN, "$TAG new odoh: $id (${odoh.name}), p: $proxy, r: $resolver")
            logEvent(
                Severity.LOW,
                "odoh transport added",
                "cause=$cause, id: $id, proxy: $proxy, resolver: $resolver",
                type = EventType.DNS_SERVER_CHANGE
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: odoh failure, res: $resolver", e)
            removeResolver(id)
            showDnsFailureNotification(context.getString(R.string.lbl_odoh), e.message ?: context.getString(R.string.system_dns_connection_failure))
            showDnsFailureToast(resolver.orEmpty())
            logEvent(
                Severity.HIGH,
                "odoh transport error",
                "cause=$cause, error adding odoh transport for resolver: $resolver, reason: ${e.message}",
                type = EventType.DNS_FAIL
            )
        }
        Logger.verbose(LOG_TAG_VPN) { "$TAG addOdohTransport done" }
    }

    private suspend fun addDnscryptTransport(id: String, cause: String = "unknown") {
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDnscryptTransport, id: $id" }
        try {
            val dc = appConfig.getConnectedDnscryptServer()
            if (dc == null || dc.dnsCryptURL.isEmpty()) {
                Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: dns-crypt is empty, cannot add transport")
                fallbackToQuad9()
                return
            }
            val url = dc.dnsCryptURL
            // add replaces the existing transport with the same id if successful
            // so no need to remove the transport before adding
            Intra.addDNSCryptTransport(tunnel, id, url)
            Logger.i(LOG_TAG_VPN, "$TAG new dnscrypt: $id (${dc.dnsCryptName}), url: $url")
            setDnscryptRelaysIfAny() // is expected to catch exceptions
            logEvent(
                Severity.LOW,
                "dnscrypt transport added",
                "cause=$cause, id: $id, url: $url",
                type = EventType.DNS_SERVER_CHANGE
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: dns crypt failure for $id", e)
            removeResolver(id)
            removeDnscryptRelaysIfAny()
            showDnsFailureNotification(context.getString(R.string.dc_dns_crypt), e.message ?: context.getString(R.string.dns_crypt_connection_failure))
            showDnscryptConnectionFailureToast()
            logEvent(
                Severity.HIGH,
                "dns crypt transport error",
                "cause=$cause, error adding dns crypt transport, reason: ${e.message}",
                type = EventType.DNS_FAIL
            )
        }
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDnscryptTransport done" }
    }

    private fun hostPort(host: String, port: Int): String =
        if (':' in host && !host.startsWith("[")) "[$host]:$port" else "$host:$port"

    private suspend fun addDnsProxyTransport(id: String, cause: String = "unknown") {
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDnsProxyTransport, id: $id" }
        try {
            val dnsProxy = appConfig.getSelectedDnsProxyDetails()
            if (dnsProxy == null || dnsProxy.proxyIP.isNullOrEmpty()) {
                Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: dns-proxy is empty, cannot add transport")
                fallbackToQuad9()
                return
            }
            // append port number to each ip if multiple ips are present else add the single ip:port
            val port = dnsProxy.proxyPort
            val ipPortCsv = dnsProxy.proxyIP?.split(",")?.joinToString(",") {
                hostPort(it.trim(), port)
            }
            // add replaces the existing transport with the same id if successful
            // so no need to remove the transport before adding
            Intra.addDNSProxy(tunnel, id, ipPortCsv)
            Logger.i(LOG_TAG_VPN, "$TAG new dns proxy: $id(${dnsProxy.proxyName}), ip: $ipPortCsv")
            logEvent(
                Severity.LOW,
                "dns proxy transport added",
                "cause=$cause, id: $id, ip: $ipPortCsv",
                type = EventType.DNS_SERVER_CHANGE
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: dns proxy failure", e)
            removeResolver(id)
            showDnsFailureNotification(context.getString(R.string.dc_dns_proxy), e.message ?: context.getString(R.string.dns_proxy_connection_failure))
            showDnsProxyConnectionFailureToast()
            logEvent(
                Severity.HIGH,
                "dns proxy transport error",
                "cause=$cause, error adding dns proxy transport, reason: ${e.message}",
                type = EventType.DNS_FAIL
            )
        }
        Logger.verbose(LOG_TAG_VPN) { "$TAG addDnsProxyTransport done" }
    }

    private fun showDnsFailureNotification(dnsType: String, message: String) {
        val notifChannelId = "DNS_failure_channel"
        ui {
            val notificationManager =
                context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager

            if (isAtleastO()) {
                val channelName = context.getString(R.string.status_dns_error)
                val importance = NotificationManager.IMPORTANCE_DEFAULT
                val channel = NotificationChannel(notifChannelId, channelName, importance)
                notificationManager.createNotificationChannel(channel)
            }

            val pendingIntent =
                Utilities.getActivityPendingIntent(
                    context,
                    Utilities.getMainActivityIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    mutable = false
                )
            val dnsErrorTxt = context.getString(R.string.status_dns_error)
            // capitalize first 3 letter of the error message (dns error => DNS Error)
            val formattedErrTxt =
                if (dnsErrorTxt.length >= 5) {
                    dnsErrorTxt.replaceRange(0, 5, dnsErrorTxt.substring(0, 5).uppercase())
                } else {
                    dnsErrorTxt
                }
            val title = context.getString(R.string.two_argument_colon, formattedErrTxt, dnsType)
            val builder =
                NotificationCompat.Builder(context, notifChannelId)
                    .setSmallIcon(R.drawable.ic_notification_icon)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
            builder.color = ContextCompat.getColor(context, getAccentColor(persistentState.theme))
            notificationManager.notifySafely(NW_ENGINE_NOTIFICATION_ID, builder.build())
        }
    }

    suspend fun unlink(cause: String = "unknown") {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip unlink ($cause)")
            return
        }
        try {
            tunnel.unlink()
            logEvent(
                Severity.MEDIUM,
                "tunnel unlinked ($cause)",
                "cause=$cause"
            )
            Logger.i(LOG_TAG_VPN, "$TAG tunnel unlinked ($cause)")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err dispose ($cause): ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "tunnel unlink error ($cause)",
                "cause=$cause, error=${e.message}",
                type = EventType.TUN_ERROR
            )
        }
    }

    fun setTunMode(
        tunnelOptionsWithoutMtu: TunnelOptions,
        cause: String = "unknown",
        logSuccess: Boolean = true
    ) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip set-tun-mode ($cause)")
            return
        }
        try {
            Settings.setTunMode(
                tunnelOptionsWithoutMtu.tunDnsMode.mode.toInt(),
                tunnelOptionsWithoutMtu.tunFirewallMode.mode,
                tunnelOptionsWithoutMtu.ptMode.id
            )
            if (logSuccess) {
                logEvent(
                    Severity.LOW,
                    "set tun mode ($cause)",
                    "cause=$cause, dns=${tunnelOptionsWithoutMtu.tunDnsMode}, fw=${tunnelOptionsWithoutMtu.tunFirewallMode}, proxy=${tunnelOptionsWithoutMtu.tunProxyMode}, pt=${tunnelOptionsWithoutMtu.ptMode}"
                )
            }
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err set tun mode ($cause): ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "set tun mode error ($cause)",
                "cause=$cause, error=${e.message}",
                type = EventType.TUN_ERROR
            )
        }
    }

    private suspend fun setDnscryptRelaysIfAny() {
        val routes: String = appConfig.getDnscryptRelayServers()
        routes.split(",").forEach {
            if (it.isBlank()) return@forEach

            Logger.i(LOG_TAG_VPN, "$TAG new dnscrypt relay: $it")
            try {
                Intra.addDNSCryptRelay(tunnel, it) // entire url is the id
                logEvent(
                    Severity.LOW,
                    "add dnscrypt relay",
                    "added dnscrypt relay $it"
                )
            } catch (ex: Exception) {
                Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: dnscrypt failure", ex)
                appConfig.removeDnscryptRelay(it)
                removeResolver(it)
                logEvent(
                    Severity.HIGH,
                    "add dnscrypt relay error",
                    "error adding dnscrypt relay $it, reason: ${ex.message}"
                )
            }
        }
    }

    private suspend fun removeDnscryptRelaysIfAny() {
        val routes: String = appConfig.getDnscryptRelayServers()
        routes.split(",").forEach {
            if (it.isBlank()) return@forEach

            Logger.i(LOG_TAG_VPN, "$TAG remove dnscrypt relay: $it")
            // remove from appConfig, as this is not from ui, but from the tunnel start up
            appConfig.removeDnscryptRelay(it)
            removeResolver(it)
        }
    }

    suspend fun addDnscryptRelay(relay: DnsCryptRelayEndpoint) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip add dnscrypt relay")
            return
        }
        try {
            Intra.addDNSCryptRelay(tunnel, relay.dnsCryptRelayURL)
            Logger.i(LOG_TAG_VPN, "$TAG new dnscrypt relay: ${relay.dnsCryptRelayURL}")
            logEvent(
                Severity.LOW,
                "add dnscrypt relay",
                "added dnscrypt relay ${relay.dnsCryptRelayURL}"
            )
        } catch (e: Exception) {
            Logger.e(
                LOG_TAG_VPN,
                "$TAG connect-tunnel: dnscrypt relay failure: ${relay.dnsCryptRelayURL}",
                e
            )
            appConfig.removeDnscryptRelay(relay.dnsCryptRelayURL)
            removeResolver(relay.dnsCryptRelayURL)
            logEvent(
                Severity.HIGH,
                "add dnscrypt relay error",
                "error adding dnscrypt relay ${relay.dnsCryptRelayURL}, reason: ${e.message}"
            )
        }
    }

    suspend fun removeDnscryptRelay(relay: DnsCryptRelayEndpoint) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip remove dnscrypt relay")
            return
        }
        try {
            // no need to remove from appConfig, as it is already removed
            val rmv = getResolver()?.remove(relay.dnsCryptRelayURL)
            Logger.i(
                LOG_TAG_VPN,
                "$TAG rmv dnscrypt relay: ${relay.dnsCryptRelayURL}, success? $rmv"
            )
            logEvent(
                Severity.LOW,
                "remove dns crypt relay",
                "remove dns crypt relay for id: ${relay.id}, url: ${relay.dnsCryptRelayURL}"
            )
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG connect-tunnel: dnscrypt rmv failure")
            logEvent(
                Severity.HIGH,
                "error; dnscrypt relay removal",
                "Error on dnscrypt relay removal for ${relay.dnsCryptRelayURL}, ${e.message}"
            )
        }
    }

    /**
     * TODO - Move these code to common place and set the tunnel mode and other parameters. Return
     * the tunnel to the adapter.
     */
    private suspend fun setSocks5Proxy(
        tunProxyMode: AppConfig.TunProxyMode,
        userName: String?,
        password: String?,
        ipAddress: String?,
        port: Int
    ) {
        val id =
            if (tunProxyMode.isTunProxyOrbot()) {
                ProxyManager.ID_ORBOT_BASE
            } else {
                ProxyManager.ID_S5_BASE
            }
        try {
            val url = constructSocks5ProxyUrl(userName, password, ipAddress, port)
            if (url.isEmpty()) {
                Logger.e(LOG_TAG_VPN, "$TAG connect-tunnel: err empty socks5 url")
                return
            }
            val res = getProxies()?.addProxy(id, url)
            // track the add so that the global proxy handler can re-add if it goes missing
            if (res != null) {
                GlobalProxyHandler.track(id)
                clearProxyFailureNotification(id)
            } else {
                GlobalProxyHandler.trackIfAbsent(id)
            }
            val maskedUser = if (!userName.isNullOrEmpty()) "***@" else ""
            Logger.i(LOG_TAG_VPN, "$TAG socks5 set ($id): $ipAddress:$port, success? ${res != null}")
            logEvent(
                Severity.LOW,
                "set socks5 proxy",
                "set socks5 proxy $maskedUser$ipAddress:$port"
            )
        } catch (e: Exception) {
            GlobalProxyHandler.trackIfAbsent(id)
            val maskedUser = if (!userName.isNullOrEmpty()) "***@" else ""
            val safeMsg = redactUrlCredentials(e.message)
            Logger.e(
                LOG_TAG_VPN,
                "$TAG connect-tunnel: err start proxy $maskedUser$ipAddress:$port: $safeMsg",
                e
            )
            logEvent(
                Severity.HIGH,
                "set socks5 proxy error",
                "error setting socks5 proxy $maskedUser$ipAddress:$port, reason: $safeMsg"
            )
        }
    }

    private fun constructSocks5ProxyUrl(
        userName: String?,
        password: String?,
        ipAddress: String?,
        port: Int
    ): String {
        try {
            // socks5://<username>:<password>@<ip>:<port>
            // convert string to url
            val proxyUrl = StringBuilder()
            proxyUrl.append("socks5://")
            if (!userName.isNullOrEmpty()) {
                // a plus sign stands for a space in forms, but for itself here
                val encUser = URLEncoder.encode(userName, Charsets.UTF_8.name()).replace("+", "%20")
                proxyUrl.append(encUser)
                if (!password.isNullOrEmpty()) {
                    val encPass = URLEncoder.encode(password, Charsets.UTF_8.name()).replace("+", "%20")
                    proxyUrl.append(":")
                    proxyUrl.append(encPass)
                }
                proxyUrl.append("@")
            }
            proxyUrl.append(hostPort(ipAddress.orEmpty(), port))
            return URI.create(proxyUrl.toString()).toASCIIString()
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err construct sock5 url: ${e.message}")
        }
        return ""
    }

    private fun showDnscryptConnectionFailureToast() {
        ui {
            showToastUiCentered(
                context.applicationContext,
                context.getString(R.string.dns_crypt_connection_failure),
                Toast.LENGTH_LONG
            )
        }
    }

    private fun showDnsFailureToast(url: String) {
        ui {
            val msg =
                context.getString(
                    R.string.two_argument_colon,
                    url,
                    context.getString(R.string.dns_proxy_connection_failure)
                )
            showToastUiCentered(context.applicationContext, msg, Toast.LENGTH_LONG)
        }
    }

    private fun showWireguardFailureToast(message: String) {
        ui { showToastUiCentered(context.applicationContext, message, Toast.LENGTH_LONG) }
    }

    private fun showDnsProxyConnectionFailureToast() {
        ui {
            showToastUiCentered(
                context.applicationContext,
                context.getString(R.string.dns_proxy_connection_failure),
                Toast.LENGTH_SHORT
            )
        }
    }

    private suspend fun setWireguardTunnelModeIfNeeded() {
        if (!appConfig.isWireGuardEnabled() && !WireguardManager.isAnyWgActive()) return

        val wgConfigs: List<Config> = WireguardManager.getActiveConfigs()
        if (wgConfigs.isEmpty()) {
            Logger.i(LOG_TAG_VPN, "$TAG no active wg-configs found")
            return
        }
        // re-order the configs so that hops are added first
        val hops = WgHopManager.getAllHop()
        Logger.debug(LOG_TAG_VPN) { "$TAG total active proxies: ${wgConfigs.size}" }
        // separate the id, hop has WG1 where id is 1
        val hopIds = hops.map { it.substring(ID_WG_BASE.length).toIntOrNull() }
        val hopConfigs = wgConfigs.filter { it.getId() in hopIds }
        val nonHopConfigs = wgConfigs.filter { it.getId() !in hopIds }
        Logger.i(LOG_TAG_VPN, "$TAG added wireguards with hops: ${hopConfigs.size}")
        // add hop wireguard first
        hopConfigs.forEach {
            val id = ID_WG_BASE + it.getId()
            addWgProxy(id)
        }
        Logger.i(LOG_TAG_VPN, "$TAG added wireguards without hops: ${nonHopConfigs.size}")
        nonHopConfigs.forEach {
            val id = ID_WG_BASE + it.getId()
            addWgProxy(id)
        }
    }

    private suspend fun addHopIfAny(origin: String) {
        // assumption: by this time the add call should have happened
        val hop = WgHopManager.getHop(origin)
        if (hop.isEmpty()) {
            Logger.i(LOG_TAG_VPN, "$TAG no hop found for $origin")
            return
        }
        // the engine would connect anew for a hop that is set already
        if (goesThrough(origin, hop)) return
        try {
            tunnel.proxies.hop(hop, origin)
            logEvent(Severity.LOW, "set hop", "set hop for $origin -> $hop")
            Logger.i(LOG_TAG_VPN, "$TAG new hop for $origin -> $hop")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err setting hop for $origin -> $hop; ${e.message}")
            showHopFailureNotification(origin, hop, err = e.message)
            logEvent(Severity.HIGH, "set hop error", "error setting hop for $origin -> $hop, reason: ${e.message}")
        }
    }

    suspend fun hopStatus(src: String, hop: String): Pair<Int?, String> {
        return try {
            val status = tunnel.proxies.getProxy(src).router().via().status()
            Logger.verbose(LOG_TAG_VPN) { "$TAG hop $src -> $hop; status: $status" }
            Pair(status, "")
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG hop failing for $src -> $hop; ${e.message}")
            Pair(null, e.message ?: "failure")
        }
    }

    suspend fun removeHop(src: String): Pair<Boolean, String> {
        var err = ""
        try {
            tunnel.proxies.hop("", src)
            Logger.i(LOG_TAG_VPN, "$TAG removed hop for $src -> empty")
            logEvent(Severity.LOW, "remove hop", "removed hop for $src")
            return Pair(true, context.getString(R.string.config_add_success_toast))
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err removing hop: $src -> empty; ${e.message}")
            err = e.message ?: "err removing hop"
            logEvent(Severity.HIGH, "remove hop error", "error removing hop for $src, reason: $err")
        }
        return Pair(false, err)
    }

    suspend fun testHop(src: String, hop: String): Pair<Boolean, String?> {
        // returns empty on success, err msg on failure
        val s = tunnel.proxies.testHop(hop, src)
        val res = s.isNullOrEmpty()
        val err = s
        if (!res) {
            Logger.w(LOG_TAG_VPN, "$TAG err testing hop: $src -> $hop; $s")
        } else {
            Logger.i(LOG_TAG_VPN, "$TAG test hop success: $src -> $hop")
        }
        return Pair(res, err)
    }

    private fun showHopFailureNotification(src: String, hop: String, err: String? = "") {
        val notifChannelId = "hop_failure_channel"
        ui {
            val notificationManager =
                context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager

            if (isAtleastO()) {
                val channelName = context.getString(R.string.hop_failure_notification_title)
                val importance = NotificationManager.IMPORTANCE_DEFAULT
                val channel = NotificationChannel(notifChannelId, channelName, importance)
                notificationManager.createNotificationChannel(channel)
            }
            val msg = context.getString(
                if (persistentState.waitForHop) R.string.mk_hop_waits else R.string.mk_hop_direct,
                nameOfWg(src),
                nameOfWg(hop)
            ) + if (!err.isNullOrEmpty()) " ($err)" else ""
            showToastUiCentered(context.applicationContext, msg, Toast.LENGTH_LONG)
            val pendingIntent =
                Utilities.getActivityPendingIntent(
                    context,
                    Utilities.getMainActivityIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    mutable = false
                )
            val builder =
                NotificationCompat.Builder(context, notifChannelId)
                    .setSmallIcon(R.drawable.ic_notification_icon)
                    .setContentTitle(msg)
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
            builder.color = ContextCompat.getColor(context, getAccentColor(persistentState.theme))
            notificationManager.notifySafely(NW_ENGINE_NOTIFICATION_ID, builder.build())
        }
    }

    private suspend fun setWireGuardDns(id: String) {
        try {
            val p = getProxies()?.getProxy(id)
            if (p == null) {
                Logger.w(LOG_TAG_VPN, "$TAG wireguard proxy not found for id: $id")
                return
            }
            Intra.addProxyDNS(tunnel, p) // dns transport has same id as the proxy (p)
            logEvent(Severity.LOW, "set wireguard dns", "set wireguard dns for id: $id")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG wireguard dns failure($id)", e)
            removeResolver(id)
            showDnsFailureToast(id)
            logEvent(Severity.HIGH, "set wireguard dns error", "wireguard dns failure for id: $id, reason: ${e.message}" )
        }
    }

    // custom socks5 (ID_S5_BASE), custom http (ID_HTTP_BASE), and orbot (ID_ORBOT_BASE /
    // ID_ORBOT_HTTP) each have their own independent flag and can run simultaneously alongside
    // wireguard proxies in the tunnel
    suspend fun setCustomProxy(@Suppress("UNUSED_PARAMETER") tunProxyMode: AppConfig.TunProxyMode) {
        customProxyMutex.withLock {
            setCustomSocks5IfNeeded()
            setCustomHttpIfNeeded()
            setOrbotIfNeeded()
        }
    }

    // Re-add the custom/Orbot proxies from the current app config. Used by the
    // global proxy handler when these proxies go missing from the tunnel.
    suspend fun readdCustomProxy() {
        customProxyMutex.withLock {
            setCustomSocks5IfNeeded()
            setCustomHttpIfNeeded()
            setOrbotIfNeeded()
        }
    }

    suspend fun readdSocks5Proxy() {
        customProxyMutex.withLock {
            setCustomSocks5IfNeeded()
        }
    }

    suspend fun readdHttpProxy() {
        customProxyMutex.withLock {
            setCustomHttpIfNeeded()
        }
    }

    suspend fun readdOrbotProxy() {
        customProxyMutex.withLock {
            setOrbotIfNeeded()
        }
    }

    // custom socks5 has its own flag independent of TunProxyMode, so it can run alongside
    // wireguard, custom http, and orbot
    private suspend fun setCustomSocks5IfNeeded() {
        if (appConfig.isCustomSocks5Enabled()) {
            addSocks5Endpoint(AppConfig.TunProxyMode.SOCKS5, appConfig.getSocks5ProxyDetails())
        }
    }

    // orbot is registered as SOCKS5 (ID_ORBOT_BASE), HTTP (ID_ORBOT_BASE), or both
    // SOCKS5 (ID_ORBOT_BASE) + HTTP (ID_ORBOT_HTTP) depending on the selected Orbot mode
    private suspend fun setOrbotIfNeeded() {
        if (!appConfig.isOrbotProxyEnabled()) return
        val orbotType = AppConfig.ProxyType.of(appConfig.getOrbotProxyType())
        when {
            orbotType.isProxyTypeSocks5() -> {
                removeProxyQuietly(ProxyManager.ID_ORBOT_HTTP)
                addSocks5Endpoint(AppConfig.TunProxyMode.ORBOT, appConfig.getOrbotSocks5Endpoint())
            }
            orbotType.isProxyTypeHttp() -> {
                removeProxyQuietly(ProxyManager.ID_ORBOT_HTTP)
                addHttpEndpoint(
                    id = ProxyManager.ID_ORBOT_BASE,
                    endpoint = appConfig.getOrbotHttpEndpoint(),
                    isOrbot = true
                )
            }
            orbotType.isProxyTypeHttpSocks5() -> {
                addSocks5Endpoint(AppConfig.TunProxyMode.ORBOT, appConfig.getOrbotSocks5Endpoint())
                addHttpEndpoint(
                    id = ProxyManager.ID_ORBOT_HTTP,
                    endpoint = appConfig.getOrbotHttpEndpoint(),
                    isOrbot = true
                )
            }
        }
    }

    private suspend fun addSocks5Endpoint(tunProxyMode: AppConfig.TunProxyMode, socks5: ProxyEndpoint?) {
        if (socks5 == null) {
            Logger.w(
                LOG_TAG_VPN,
                "$TAG could not fetch socks5 details for proxyMode: $tunProxyMode"
            )
            return
        }
        setSocks5Proxy(
            tunProxyMode,
            socks5.userName,
            socks5.password,
            socks5.proxyIP,
            socks5.proxyPort
        )
        Logger.i(LOG_TAG_VPN, "$TAG Socks5 mode set: " + socks5.proxyIP + "," + socks5.proxyPort)
    }

    private suspend fun removeProxyQuietly(id: String) {
        GlobalProxyHandler.untrack(id)
        clearProxyFailureNotification(id)
        if (!tunnel.isConnected) return
        try {
            getProxies()?.removeProxy(id)
        } catch (_: Exception) {
            // ignore when proxy was not present
        }
    }

    suspend fun removeCustomSocks5Proxy() {
        customProxyMutex.withLock {
            // untrack unconditionally so a disabled/removed proxy is never re-added
            GlobalProxyHandler.untrack(ProxyManager.ID_S5_BASE)
            clearProxyFailureNotification(ProxyManager.ID_S5_BASE)
            if (!tunnel.isConnected) {
                Logger.w(LOG_TAG_VPN, "$TAG no tunnel, skip remove socks5")
                return@withLock
            }
            try {
                getProxies()?.removeProxy(ProxyManager.ID_S5_BASE)
                logEvent(Severity.LOW, "remove socks5 proxy", "removed custom socks5 proxy")
                Logger.i(LOG_TAG_VPN, "$TAG removed custom socks5 proxy")
            } catch (e: Exception) {
                Logger.e(LOG_TAG_VPN, "$TAG err removing socks5 proxy: ${e.message}", e)
            }
        }
    }

    suspend fun removeCustomHttpProxy() {
        customProxyMutex.withLock {
            GlobalProxyHandler.untrack(ProxyManager.ID_HTTP_BASE)
            clearProxyFailureNotification(ProxyManager.ID_HTTP_BASE)
            if (!tunnel.isConnected) {
                Logger.w(LOG_TAG_VPN, "$TAG no tunnel, skip remove http")
                return@withLock
            }
            try {
                getProxies()?.removeProxy(ProxyManager.ID_HTTP_BASE)
                logEvent(Severity.LOW, "remove http proxy", "removed custom http proxy")
                Logger.i(LOG_TAG_VPN, "$TAG removed custom http proxy")
            } catch (e: Exception) {
                Logger.e(LOG_TAG_VPN, "$TAG err removing http proxy: ${e.message}", e)
            }
        }
    }

    suspend fun removeOrbotProxy() {
        customProxyMutex.withLock {
            GlobalProxyHandler.untrack(ProxyManager.ID_ORBOT_BASE)
            GlobalProxyHandler.untrack(ProxyManager.ID_ORBOT_HTTP)
            clearProxyFailureNotification(ProxyManager.ID_ORBOT_BASE)
            clearProxyFailureNotification(ProxyManager.ID_ORBOT_HTTP)
            if (!tunnel.isConnected) {
                Logger.w(LOG_TAG_VPN, "$TAG no tunnel, skip remove orbot")
                return@withLock
            }
            try {
                runCatching { getProxies()?.removeProxy(ProxyManager.ID_ORBOT_BASE) }
                runCatching { getProxies()?.removeProxy(ProxyManager.ID_ORBOT_HTTP) }
                logEvent(Severity.LOW, "remove orbot proxy", "removed orbot proxy")
                Logger.i(LOG_TAG_VPN, "$TAG removed orbot proxy")
            } catch (e: Exception) {
                Logger.e(LOG_TAG_VPN, "$TAG err removing orbot proxy: ${e.message}", e)
            }
        }
    }

    suspend fun getProxyStatusById(id: String): Pair<Int?, String> {
        return try {
            val status = getProxies()?.getProxy(id)?.status()
            Logger.verbose(LOG_TAG_VPN) { "$TAG proxy status($id): $status" }
            Pair(status, "")
        } catch (ex: Exception) {
            Logger.i(LOG_TAG_VPN, "$TAG err getProxy($id), reason: ${ex.message}")
            Pair(null, ex.message.orEmpty())
        }
    }

    suspend fun getProxyAddrById(id: String): String? {
        return try {
            getProxies()?.getProxy(id)?.addr
        } catch (ex: Exception) {
            Logger.i(LOG_TAG_VPN, "$TAG err getProxyAddr($id), reason: ${ex.message}")
            null
        }
    }

    // custom http has its own flag independent of TunProxyMode, so it can run alongside
    // wireguard, custom socks5, and orbot
    private suspend fun setCustomHttpIfNeeded() {
        if (!appConfig.isCustomHttpProxyEnabled()) return
        addHttpEndpoint(
            id = ProxyManager.ID_HTTP_BASE,
            endpoint = appConfig.getHttpProxyDetails(),
            isOrbot = false
        )
    }

    private suspend fun addHttpEndpoint(id: String, endpoint: ProxyEndpoint?, isOrbot: Boolean) {
        if (endpoint == null) {
            Logger.e(LOG_TAG_VPN, "$TAG could not fetch http proxy details for id: $id")
            return
        }
        val httpProxyUrl = endpoint.proxyIP
        if (httpProxyUrl.isNullOrBlank()) {
            Logger.e(LOG_TAG_VPN, "$TAG empty http proxy url for id: $id")
            return
        }

        val safeDisplayUrl =
            CustomProxyHelper.redactHttpEndpointDisplay(endpoint).ifBlank { "<redacted>" }
        try {
            val p = getProxies()?.addProxy(id, httpProxyUrl)
            // track the add so that the global proxy handler can re-add if it goes missing
            if (p != null) {
                GlobalProxyHandler.track(id)
                clearProxyFailureNotification(id)
            } else {
                GlobalProxyHandler.trackIfAbsent(id)
            }
            logEvent(Severity.LOW, "set http proxy", "set http proxy with id: $id, url: $safeDisplayUrl")
            Logger.i(LOG_TAG_VPN, "$TAG http proxy set ($id), url: $safeDisplayUrl, success? ${p != null}")
        } catch (e: Exception) {
            GlobalProxyHandler.trackIfAbsent(id)
            val safeErr = redactUrlCredentials(e.message)
            logEvent(Severity.HIGH, "set http proxy error", "error setting http proxy ($id), reason: $safeErr")
            Logger.e(LOG_TAG_VPN, "$TAG error setting http proxy ($id, orbot=$isOrbot): $safeErr", e)
            showProxyFailureNotification(id, safeErr)
        }
    }

    private fun clearProxyFailureNotification(proxyId: String) {
        proxyFailureNotifState?.remove(proxyId)
        try {
            val nm = context.getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(proxyId, PROXY_FAILURE_NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    private fun clearAllProxyFailureNotifications() {
        val ids = proxyFailureNotifState?.keys?.toList().orEmpty()
        ids.forEach { clearProxyFailureNotification(it) }
    }

    private fun showProxyFailureNotification(proxyId: String, err: String?) {
        val safeErr = redactUrlCredentials(err)
        val now = elapsedRealtime()
        val state = failureNotifState()
        val prev = state[proxyId]
        if (prev != null && prev.first == safeErr && now - prev.second < 5 * 60_000L) {
            return
        }
        state[proxyId] = safeErr to now

        val notifChannelId = OrbotHelper.NOTIF_CHANNEL_ID_PROXY_ALERTS
        ui {
            val notificationManager =
                context.getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return@ui

            if (isAtleastO()) {
                val channelName = context.getString(R.string.notif_channel_proxy_failure)
                val description = context.resources.getString(R.string.notif_channel_desc_proxy_failure)
                val importance = NotificationManager.IMPORTANCE_DEFAULT
                val channel = NotificationChannel(notifChannelId, channelName, importance)
                channel.description = description
                notificationManager.createNotificationChannel(channel)
            }

            val pendingIntent =
                Utilities.getActivityPendingIntent(
                    context,
                    Utilities.getMainActivityIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    mutable = false
                )
            val title = context.getString(
                R.string.two_argument_colon,
                context.getString(R.string.notif_channel_proxy_failure),
                proxyId
            )
            val baseMsg = context.getString(R.string.settings_http_proxy_error_text4)
            val message = if (safeErr.isNotBlank()) "$baseMsg ($safeErr)" else baseMsg
            val builder =
                NotificationCompat.Builder(context, notifChannelId)
                    .setSmallIcon(R.drawable.ic_notification_icon)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
            builder.color = ContextCompat.getColor(context, getAccentColor(persistentState.theme))
            notificationManager.notifySafely(proxyId, PROXY_FAILURE_NOTIFICATION_ID, builder.build())
        }
    }

    suspend fun removeWgProxy(id: Int) {
        val wgId = ID_WG_BASE + id
        // untrack unconditionally so a disabled/deleted config is never re-added
        GlobalProxyHandler.untrack(wgId)
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip remove wg")
            logEvent(Severity.CRITICAL, "remove wg proxy", "removeWgProxy called with no tunnel")
            return
        }
        try {
            getProxies()?.removeProxy(wgId)
            removeResolver(wgId)
            logEvent(Severity.LOW, "remove wg proxy", "removed wg proxy with id: $wgId")
            Logger.i(LOG_TAG_VPN, "$TAG remove wireguard proxy with id: $id")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err removing wireguard proxy: ${e.message}", e)
            logEvent(Severity.HIGH, "remove wg proxy error", "err removing wg proxy with id: $id, reason: ${e.message}" )
        }
    }

    suspend fun addWgProxy(id: String, force: Boolean = false) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip add wg")
            logEvent(Severity.CRITICAL, "add wg proxy", "addWgProxy called with no tunnel")
            return
        }
        try {
            val proxyId: Int? = id.substring(ID_WG_BASE.length).toIntOrNull()
            if (proxyId == null) {
                Logger.e(LOG_TAG_VPN, "$TAG invalid wg proxy id: $id")
                return
            }
            try {
                if (!force && getProxies()?.getProxy(id) != null) {
                    GlobalProxyHandler.trackIfAbsent(id)
                    Logger.i(LOG_TAG_VPN, "$TAG wg proxy already exists in tunnel $id")
                    return
                }
            } catch (_: Exception) {
                Logger.i(LOG_TAG_VPN, "$TAG wg proxy not found in tunnel $id, proceed adding")
            }

            // one whose file cannot be read stays unknown to the tunnel, which then blocks its traffic
            val wgConfig = WireguardManager.getConfigById(proxyId) ?: return
            val isOneWg = WireguardManager.getOneWireGuardProxyId() == proxyId
            val hop = WgHopManager.getHop(id)
            val isHopRunning = isActiveWg(hop)
            if (!isOneWg) checkAndAddProxyForHopIfNeeded(id)
            val skipListenPort = !isOneWg && persistentState.randomizeListenPort
            val wgUserSpaceString = wgConfig.toWgUserspaceString(skipListenPort, ignoreKeepalive = persistentState.wgIgnoreKeepalive)
            // without its hop, it would reach its server directly and show it the real address. A single
            // vpn does not start its hop, so it can only wait for one that runs
            val waits = persistentState.waitForHop && hop.isNotEmpty() && (isHopRunning || !isOneWg)
            val p = getProxies()?.addProxy(id, if (waits) NEEDS_HOP + wgUserSpaceString else wgUserSpaceString)
            // at once, for one that does not wait. A hop that only starts now is set once it runs, see handleOnWgAdded
            if (p != null && isHopRunning) addHopIfAny(id)
            // track the add so that the global proxy handler can re-add if it goes missing
            if (p != null) {
                GlobalProxyHandler.track(id)
            } else {
                GlobalProxyHandler.trackIfAbsent(id)
            }
            Logger.i(LOG_TAG_VPN, "$TAG added wireguard proxy with $id; success? ${p != null}")
            logEvent(Severity.LOW, "add wg proxy", "added wg proxy with id: $id, oneWg? $isOneWg")
        } catch (e: Exception) {
            GlobalProxyHandler.trackIfAbsent(id)
            Logger.e(LOG_TAG_VPN, "$TAG err adding wireguard proxy: ${e.message}", e)
            // do not auto remove failed wg proxy, let the user decide hop UI
            // WireguardManager.disableConfig(id)
            showWireguardFailureToast(
                e.message ?: context.getString(R.string.wireguard_connection_error)
            )
            logEvent(Severity.HIGH, "add wg proxy error", "err adding wg proxy with id: $id, reason: ${e.message}" )
        }
    }

    suspend fun handleOnWgAdded(id: String) {
        // before the ping, which would otherwise go to the server directly
        addHopIfAny(id)
        setWireGuardDns(id)
        // initiate a ping request to the wg proxy
        initiateWgPing(id)
        // those that go through this one, and may have started before it
        WgHopManager.getMapByHop(id).map { it.src }.filter { isActiveWg(it) && isInTunnel(it) }.forEach { addHopIfAny(it) }
    }

    private fun nameOfWg(id: String): String =
        id.removePrefix(ID_WG_BASE).toIntOrNull()?.let { WireguardManager.getConfigFilesById(it)?.name } ?: id

    private fun isActiveWg(id: String): Boolean {
        val wgId = id.removePrefix(ID_WG_BASE).toIntOrNull() ?: return false
        return WireguardManager.getConfigFilesById(wgId)?.isActive == true
    }

    private suspend fun isInTunnel(id: String): Boolean = runCatching { getProxies()?.getProxy(id) }.getOrNull() != null

    private suspend fun goesThrough(origin: String, hop: String): Boolean =
        runCatching { getProxies()?.getProxy(origin)?.router()?.via()?.id() }.getOrNull() == hop

    private suspend fun checkAndAddProxyForHopIfNeeded(id: String) {
        // see if there is hop for this proxy, start the hop-wg if not started
        try {
            val hop = WgHopManager.getHop(id)
            val hopId = hop.substring(ID_WG_BASE.length).toIntOrNull()
            if (hopId == null) { // hop can be empty, in that case, return
                Logger.w(LOG_TAG_VPN, "$TAG no hop for $id")
                return
            }
            Logger.i(LOG_TAG_VPN, "$TAG start hop config: $hop")
            // this will enable the config and initiate the add proxy to the tunnel
            WireguardManager.enableHop(hopId)
        } catch (_: Exception) {}
    }

    suspend fun closeConnections(connIds: List<String>, isUid: Boolean = false, reason: String) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip closeConns")
            logEvent(Severity.CRITICAL, "close connections", "closeConnections called with no tunnel")
            return
        }

        if (connIds.isEmpty()) {
            val res = tunnel.closeConns("") // closes all connections
            Logger.i(LOG_TAG_VPN, "$TAG close all connections($connIds), res: $res")
            logEvent(Severity.LOW, "close conns", "close all connections, reason: $reason, res: $res")
            return
        }

        val connIdsStr = connIds.joinToString(",")
        // there maybe chance that the res can be empty, when the conns are already closed
        val res = tunnel.closeConns(connIdsStr)
        val closedConns = res.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        // check if all connections are closed. for any connIds not present in the result,
        // mark their database entries as closed. These connections were either closed when
        // the tunnel was disconnected or were missed during database update.
        val diff = connIds.filter { !closedConns.contains(it) }
        // check if the elements in the diff has the size equal to the connIds size,
        // there can be case where the connIds contains uid,
        if (diff.isNotEmpty()) {
            try {
                if (isUid) {
                    // close the connections for all the uids in the diff
                    val uids = diff.mapNotNull { it.toIntOrNull() }
                    connTrackerDb.closeConnectionForUids(uids, reason)
                    // event for closed conns is not needed, as bulk update triggers unnecessary events
                    Logger.i(LOG_TAG_VPN, "$TAG closeConns: $connIds, res: $res, uids: $uids, reason: $reason")
                    logEvent(Severity.LOW, "close conns", "close connections for uid $uids, reason: $reason, res: ${closedConns.size}")
                } else {
                    connTrackerDb.closeConnections(diff, reason)
                    logEvent(Severity.LOW, "close conns", "close all connections, res: ${closedConns.size}")
                    Logger.i(LOG_TAG_VPN, "$TAG closeConns: $connIds, res: $res, ids: $diff, reason: $reason")
                }
            } catch (e: Exception) {
                Logger.i(LOG_TAG_VPN, "$TAG err closing connections: ${e.message}")
                logEvent(Severity.MEDIUM, "close conns error", "err closing connections for diff: $diff, reason: ${e.message}")
            }
        } else {
            logEvent(Severity.LOW, "close conns", "closed all requested connections, connIds: $connIds, isUid: $isUid, reason: $reason, closed: ${closedConns.size}")
            Logger.i(LOG_TAG_VPN, "$TAG closeConns: $connIds, res: $res, reason: $reason")
        }
        Logger.i(LOG_TAG_VPN, "$TAG close connection: $connIds, res: $res")
    }

    private suspend fun refreshWgProxy(id: String) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip refreshing wg")
            return
        }

        try {
            getProxies()?.getProxy(id)?.refresh()
            Logger.i(LOG_TAG_VPN, "$TAG wg proxy refreshed: $id")
            logEvent(Severity.LOW, "refresh wg proxy", "refreshed wg proxy with id: $id")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err refreshing wg proxy: ${e.message}", e)
            logEvent(Severity.HIGH, "refresh wg proxy error", "err refreshing wg proxy with id: $id, reason: ${e.message}" )
        }
    }

    /**
     * Refreshes proxies in Firestack and re-adds any missing/degraded WireGuard or
     * custom SOCKS5/HTTP/Orbot proxies without modifying pause/resume state.
     */
    suspend fun refreshAndReAddProxies(cause: String = "unknown") {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip refreshing proxies ($cause)")
            return
        }
        try {
            // refresh proxies should never return error/exception
            val res = getProxies()?.refreshProxies()
            Logger.i(LOG_TAG_VPN, "$TAG wg refresh proxies ($cause): $res")
            // re-add the proxies if not available in the tunnel
            val wgConfigs: List<Config> = WireguardManager.getActiveConfigs()
            refreshOrReAddProxies(wgConfigs)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err refreshing proxies ($cause): ${e.message}", e)
            logEvent(Severity.HIGH, "refresh proxies error", "err refreshing proxies ($cause), reason: ${e.message}")
        }
    }

    /**
     * Refreshes or re-adds the wireguard proxies that are missing (null) or in a
     * degraded state (TNT: proxy UP but not responding).
     */
    private suspend fun refreshOrReAddProxies(
        wgConfigs: List<Config>
    ) {
        val avoidReaddingProxies = true
        // re-add wireguard proxies in case of failure, consider proxy stats TNT as a failure
        // TNT means proxy UP but not responding
        wgConfigs.forEach {
            val id = ID_WG_BASE + it.getId()
            val stats = getProxyStatusById(id).first
            if (stats == null) {
                addWgProxy(id, true)
                Logger.w(LOG_TAG_VPN, "$TAG proxy stats for $id is null, re-adding wg id: $id")
            } else if (stats == Backend.TNT) {
                Logger.w(LOG_TAG_VPN, "$TAG proxy stats for $id is null or tnt, $stats, re-adding? $avoidReaddingProxies")
                // there are cases where the proxy needs to be re-added, so pingOrReAddProxy
                // case: some of the wg proxies are added to tunnel but erring out, so
                // re-adding those proxies seems working, work around for now until the
                // re-add logic is handled in go-tun
                // (github.com/celzero/firestack/blob/61187f88c1/intra/ipn/wgproxy.go#L404)
                if (avoidReaddingProxies) {
                    refreshWgProxy(id)
                } else {
                    addWgProxy(id, true)
                }
            }
        }
        // re-add custom socks5, custom http, or orbot proxies if enabled in appConfig
        // but missing from the tunnel (e.g., on manual proxy refresh)
        customProxyMutex.withLock {
            if (appConfig.isCustomSocks5Enabled() && getProxyStatusById(ProxyManager.ID_S5_BASE).first == null) {
                Logger.w(LOG_TAG_VPN, "$TAG proxy stats for ${ProxyManager.ID_S5_BASE} is null, re-adding custom socks5")
                setCustomSocks5IfNeeded()
            }
            if (appConfig.isCustomHttpProxyEnabled() && getProxyStatusById(ProxyManager.ID_HTTP_BASE).first == null) {
                Logger.w(LOG_TAG_VPN, "$TAG proxy stats for ${ProxyManager.ID_HTTP_BASE} is null, re-adding custom http")
                setCustomHttpIfNeeded()
            }
            if (appConfig.isOrbotProxyEnabled()) {
                val orbotType = AppConfig.ProxyType.of(appConfig.getOrbotProxyType())
                val missingBase = getProxyStatusById(ProxyManager.ID_ORBOT_BASE).first == null
                val missingHttp =
                    orbotType.isProxyTypeHttpSocks5() &&
                        getProxyStatusById(ProxyManager.ID_ORBOT_HTTP).first == null
                if (missingBase || missingHttp) {
                    Logger.w(LOG_TAG_VPN, "$TAG orbot proxy missing (base=$missingBase, http=$missingHttp), re-adding orbot")
                    setOrbotIfNeeded()
                }
            }
        }
    }

    /**
     * Pauses or resumes the wireguard proxies based on the active network state
     * (mobile data active / wifi active / current ssid).
     */
    suspend fun pauseAndResumeProxies(
        wgConfigs: List<Config>,
        isMobileActive: Boolean,
        isWifiActive: Boolean,
        ssid: String,
        hasActiveNetwork: Boolean = isMobileActive || isWifiActive
    ) {
        if (!tunnel.isConnected) {
            Logger.debug(LOG_TAG_VPN) { "$TAG no tunnel, skip pausing/resuming proxies" }
            return
        }
        // when external wireguard automation is enabled, the network
        // observer must not pause/resume wg proxies, or it would undo tasker's state,
        // see VpnControlReceiver
        val wgTaskerOwned = persistentState.wgTaskerAutomationEnabled
        if (wgTaskerOwned) {
            Logger.i(
                LOG_TAG_VPN,
                "$TAG wg tasker automation enabled, skipping network-driven wg pause/resume"
            )
        }
        wgConfigs.forEach {
            if (wgTaskerOwned) return@forEach
            val id = ID_WG_BASE + it.getId()
            val files = WireguardManager.getConfigFilesById(it.getId())
            // if the proxy is one-wg then mobile-only/ssid automation doesn't apply
            val isWireGuardMobileOnly = files?.useOnlyOnMetered == true && !files.oneWireGuard
            val useOnlyOnSsid = files?.ssidEnabled == true && !files.oneWireGuard
            val configuredSsids = files?.ssids.orEmpty()
            val decision =
                ProxyAutomationEvaluator.evaluate(
                    mobileOnly = isWireGuardMobileOnly,
                    isMobileActive = isMobileActive,
                    ssidBased = useOnlyOnSsid,
                    isWifiActive = isWifiActive,
                    hasActiveNetwork = hasActiveNetwork,
                    configuredSsids = configuredSsids,
                    ssid = ssid,
                    matchesSsidList = WireguardManager::matchesSsidList
                )

            Logger.debug(LOG_TAG_VPN) {
                "$TAG refresh proxy: $id, mobileOnly: $isWireGuardMobileOnly, useOnlyOnSsid: $useOnlyOnSsid, " +
                    "isMobileActive: $isMobileActive, isWifiActive: $isWifiActive, canResume: ${decision.canResume}"
            }
            val stats = getProxyStatusById(id).first
            if (decision.isRestricted) {
                if (decision.canResume) {
                    if (stats == Backend.TPU) {
                        val res = resumeWireguard(id)
                        Logger.i(LOG_TAG_VPN, "$TAG resumed proxy: $id, res: $res")
                        logEvent(
                            Severity.LOW,
                            "wireguard proxy resumed",
                            "Wireguard proxy with id $id resumed"
                        )
                    }
                } else if (stats != null && stats != Backend.TPU && stats != Backend.END) {
                    val res = pauseWireguard(id)
                    Logger.i(LOG_TAG_VPN, "$TAG paused proxy (${decision.pauseReason}): $id, res: $res")
                    logEvent(
                        Severity.LOW,
                        "wireguard proxy paused",
                        "Wireguard proxy with id $id paused, reason: ${decision.pauseReason}"
                    )
                }
            } else if (stats == Backend.TPU) {
                val res = resumeWireguard(id)
                Logger.i(LOG_TAG_VPN, "$TAG resumed proxy (unrestricted): $id, res: $res")
                logEvent(
                    Severity.LOW,
                    "wireguard proxy resumed",
                    "Wireguard proxy with id $id resumed successfully"
                )
            }
        }
    }

    suspend fun getProxyStats(id: String): RouterStats? {
        return try {
            val stats = getProxies()?.getProxy(id)?.router()?.stat()
            Logger.debug(LOG_TAG_VPN) { "$TAG proxy stats: $stats" }
            stats
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err getting proxy stats($id): ${e.message}")
            null
        }
    }

    suspend fun getWireGuardStats(id: String): WireguardManager.WgStats? {
        return try {
            val proxy = getProxies()?.getProxy(id)

            val router = proxy?.router()
            val stat = router?.stat()
            val mtu = router?.mtu()
            val ip4 = router?.iP4()
            val ip6 = router?.iP6()
            val addr = proxy?.addr

            WireguardManager.WgStats(stat, mtu, ip4, ip6, addr)
        } catch (_: java.util.concurrent.TimeoutException) {
            Logger.w(LOG_TAG_VPN, "$TAG timeout getting wg stats($id)")
            null
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err getting wg stats($id): ${e.message}")
            null
        }
    }

    suspend fun getLocalProxyStatsById(id: String): ProxyManager.ProxyStats? {
        return try {
            val proxy = getProxies()?.getProxy(id)
            val router = proxy?.router()
            val stat = router?.stat()
            val ip4 = router?.iP4()
            val ip6 = router?.iP6()
            val addr = proxy?.addr

            ProxyManager.ProxyStats(stat, ip4, ip6, addr)
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err getting local proxy stats($id): ${e.message}")
            null
        }
    }

    suspend fun pauseWireguard(id: String): Boolean {
        return try {
            val res = getProxies()?.getProxy(id)?.pause()
            Logger.i(LOG_TAG_VPN, "$TAG paused wg proxy: $id, res: $res")
            logEvent(
                Severity.LOW,
                "wireguard proxy paused",
                "Wireguard proxy with id $id paused successfully"
            )
            res ?: false
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err pausing wg proxy($id): ${e.message}", e)
            logEvent(
                Severity.MEDIUM,
                "wireguard proxy pause failure",
                "Wireguard proxy with id $id failed to pause: ${e.message}"
            )
            false
        }
    }

    suspend fun resumeWireguard(id: String): Boolean {
        return try {
            val res = getProxies()?.getProxy(id)?.resume()
            Logger.i(LOG_TAG_VPN, "$TAG resumed wg proxy: $id, res: $res")
            res ?: false
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err resuming wg proxy($id): ${e.message}", e)
            false
        }
    }

    suspend fun getNetStat(): NetStat? {
        return try {
            tunnel.stat()
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err getting net stat: ${e.message}")
            null
        }
    }

    suspend fun getDnsStatus(id: String): Int? {
        try {
            val transport = getResolver()?.get(id)
            val tid = transport?.id()
            val status = transport?.status()
            // some special transports like blockfree, preferred, alg etc are handled specially.
            // in those cases, if the transport id is not there, it will serve the default transport
            // so return null in those cases
            if (tid != id) {
                Logger.debug(LOG_TAG_VPN) { "$TAG dns status; not desired transport($id), return null" }
                return null
            }
            Logger.debug(LOG_TAG_VPN) { "$TAG dns status($id): $status for tid: $tid" }
            return status
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err dns status($id): ${e.message}")
        }
        return null
    }

    suspend fun getDnsIps(id: String): String? {
        try {
            val ips = getResolver()?.getIPs(id)
            Logger.debug(LOG_TAG_VPN) { "$TAG dns ips($id): $ips" }
            return ips
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err dns ips($id): ${e.message}")
            return null
        }
    }

    fun hasTunnel(): Boolean {
        return tunnel.isConnected
    }

    suspend fun refreshResolvers(cause: String = "unknown") {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip refreshing resolvers ($cause)")
            return
        }

        val id = if (appConfig.isSmartDnsEnabled()) Backend.Plus else Backend.Preferred
        val mainDnsStatus = getDnsStatus(id)
        val mainDnsOK = mainDnsStatus != null && mainDnsStatus != Backend.DEnd
        Logger.i(LOG_TAG_VPN, "preferred/plus set? ${mainDnsOK}, if not set it again ($cause)")

        if (!mainDnsOK) {
            addTransport("refreshResolvers:$cause")
        }

        Logger.i(LOG_TAG_VPN, "$TAG refresh resolvers ($cause)")
        try {
            getResolver()?.refresh()
            logEvent(
                Severity.LOW,
                "refresh resolvers ($cause)",
                "cause=$cause, id=$id, mainDnsOK=$mainDnsOK, readded=${!mainDnsOK}",
                type = EventType.DNS_SERVER_CHANGE
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err refreshing resolvers ($cause): ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "refresh resolvers failed ($cause)",
                "cause=$cause, id=$id, error=${e.message}",
                type = EventType.DNS_FAIL
            )
        }
    }

    suspend fun refreshProxies() {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip refreshing proxies")
            return
        }
        Logger.i(LOG_TAG_VPN, "$TAG refresh proxies")

        try {
            tunnel.proxies.refreshProxies()
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err refreshing proxies: ${e.message}", e)
        }
    }

    suspend fun closeTun(cause: String = "unknown") {
        clearAllProxyFailureNotifications()
        try {
            tunnel.services?.removeAll()
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err stopping remote services on closeTun: ${e.message}")
        }
        try {
            if (tunnel.isConnected) {
                // this is not the only place where tunnel is disconnected
                // netstack can also close the tunnel on errors
                tunnel.disconnect()
                logEvent(
                    Severity.MEDIUM,
                    "tunnel disconnected ($cause)",
                    "cause=$cause",
                    type = EventType.TUN_CLOSED
                )
            } else {
                Logger.i(LOG_TAG_VPN, "$TAG tunnel already disconnected ($cause)")
                logEvent(
                    Severity.LOW,
                    "tunnel already disconnected ($cause)",
                    "cause=$cause",
                    type = EventType.TUN_CLOSED
                )
            }
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err disconnect tunnel ($cause): ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "tunnel disconnect failure ($cause)",
                "cause=$cause, error=${e.message}",
                type = EventType.TUN_ERROR
            )
        }
    }

    private fun newDefaultTransport(url: String): DefaultDNS? {
        val fallbackDns = getDefaultFallbackDns()
        try {
            // when the url is empty, set the default transport to 9.9.9.9, 2620:fe::fe or
            // null based on the value of SKIP_DEFAULT_DNS_ON_INIT
            if (url.isEmpty()) { // empty url denotes default dns set to none (system dns)
                if (SKIP_DEFAULT_DNS_ON_INIT && !persistentState.routeRethinkInRethink) {
                    Logger.i(LOG_TAG_VPN, "$TAG set default dns to null, as url is empty")
                    return null
                }
                Logger.i(LOG_TAG_VPN, "$TAG set default dns to $fallbackDns, as url is empty")
                return Intra.newDefaultDNS(Backend.DNS53, fallbackDns, "")
            }
            val ips: String = getIpString(context, url)
            Logger.debug(LOG_TAG_VPN) { "$TAG default dns url: $url ips: $ips" }
            val res = if (url.contains("http")) {
                Intra.newDefaultDNS(Backend.DOH, url, ips)
            } else {
                // no need to set ips for dns53
                Intra.newDefaultDNS(Backend.DNS53, url, "")
            }
            Logger.i(LOG_TAG_VPN, "$TAG new default dns: $url, $ips, success? ${res != null}")
            return res
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err new default dns($url): ${e.message}", e)
            // most of the android devices have google dns, so add it as default transport
            // TODO: notify the user that the default transport could not be set
            try {
                Logger.i(LOG_TAG_VPN, "$TAG; fallback; set default dns to $fallbackDns")
                return Intra.newDefaultDNS(Backend.DNS53, fallbackDns, "")
            } catch (e: Exception) {
                Logger.crash(LOG_TAG_VPN, "$TAG err add $fallbackDns dns: ${e.message}", e)
                return null
            }
        }
    }

    private fun getDefaultFallbackDns(): String {
        return try {
            val netDns1 = System.getProperty("net.dns1")
            val netDns2 = System.getProperty("net.dns2")
            if (netDns1?.isNotEmpty() == true && netDns2?.isNotEmpty() == true) {
                "$netDns1,$netDns2"
            } else if (netDns1?.isNotEmpty() == true) {
                netDns1
            } else if (netDns2?.isNotEmpty() == true) {
                netDns2
            } else {
                BOOTSTRAP_DNS_IF_NET_DNS_EMPTY
            }
        } catch (_: Exception) {
            BOOTSTRAP_DNS_IF_NET_DNS_EMPTY
        }
    }

    suspend fun addDefaultTransport(url: String?, cause: String = "unknown"): Boolean {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip add default dns ($cause)")
            return false
        }
        var type = Backend.DNS53
        val fallbackUrl = getDefaultFallbackDns()

        val usingSysDnsAsDefaultDns = isDefaultDnsNone()
        var usingGoos = fallbackUrl.isEmpty() // always false here, as fallbackUrl is not empty
        // make the tun to use goos as default transport if the system dns is set as none in
        // persistent state and not in rinr mode, as in that case the system dns
        if (SET_SYS_DNS_AS_DEFAULT_IFF_LOOPBACK && !persistentState.routeRethinkInRethink) {
            usingGoos = usingSysDnsAsDefaultDns
        }

        // default transport is always sent to Ipn.Exit in the go code and so dns
        // request sent to the default transport will not be looped back into the tunnel
        return try {
            // when the url is empty, set the default transport to fallbackUrl
            if (url.isNullOrEmpty()) {
                Logger.i(LOG_TAG_VPN, "$TAG url empty, set default dns to $type, $fallbackUrl, usingGoos: $usingGoos ($cause)")
                if (usingGoos) {
                    Intra.addDefaultTransport(tunnel, "", "", "")
                } else {
                    Intra.addDefaultTransport(tunnel, type, fallbackUrl, "")
                }
                logEvent(
                    Severity.LOW,
                    "set default dns ($cause)",
                    "cause=$cause, url=<empty>, usingGoos=$usingGoos, fallback=$fallbackUrl, type=$type",
                    type = EventType.DNS_SERVER_CHANGE
                )
                return true
            } else if (url.contains("http")) {
                type = Backend.DOH
            }

            val ips: String = getIpString(context, url)
            Intra.addDefaultTransport(tunnel, type, url, ips)
            logEvent(
                Severity.LOW,
                "set default dns ($cause)",
                "cause=$cause, url=$url, ips=$ips, type=$type",
                type = EventType.DNS_SERVER_CHANGE
            )
            Logger.i(LOG_TAG_VPN, "$TAG default dns set ($cause), url: $url ips: $ips, type: $type")
            true
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err new default dns($url, $cause): ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "set default dns failed ($cause)",
                "cause=$cause, url=$url, usingGoos=$usingGoos, fallback=$fallbackUrl, error=${e.message}",
                type = EventType.DNS_FAIL
            )
            // most of the android devices have google dns, so add it as default transport
            // TODO: notify the user that the default transport could not be set
            return try {
                if (usingGoos) {
                    Logger.i(LOG_TAG_VPN, "$TAG; fallback; set empty default dns, usingGoos: $usingGoos ($cause)")
                    Intra.addDefaultTransport(tunnel, "", "", "")
                } else {
                    Logger.i(LOG_TAG_VPN, "$TAG; fallback; set default dns to $fallbackUrl ($cause)")
                    Intra.addDefaultTransport(tunnel, type, fallbackUrl, "")
                }
                logEvent(
                    Severity.MEDIUM,
                    "set default dns fallback ($cause)",
                    "cause=$cause, usingGoos=$usingGoos, fallback=$fallbackUrl",
                    type = EventType.DNS_SERVER_CHANGE
                )
                true
            } catch (e: Exception) {
                // fixme: this is not expected to happen, should show a notification?
                Logger.e(LOG_TAG_VPN, "$TAG err add $fallbackUrl transport ($cause): ${e.message}", e)
                false
            }
        }
    }

    private fun isDefaultDnsNone(): Boolean {
        // if none is set then the url will either be empty or will not be one of the default dns
        return persistentState.defaultDnsUrl.isEmpty() ||
                !Constants.DEFAULT_DNS_LIST.any { it.url == persistentState.defaultDnsUrl }
    }

    suspend fun getSystemDns(): String? {
        return try {
            val sysDns = getResolver()?.get(Backend.System)?.addr
            Logger.i(LOG_TAG_VPN, "$TAG get system dns: $sysDns")
            sysDns
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err get system dns: ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "get system dns failed",
                "Error: ${e.message}"
            )
            ""
        }
    }

    suspend fun notifyLoopback() {
        val t = persistentState.routeRethinkInRethink
        try {
            Intra.loopback(t)
            Logger.i(LOG_TAG_VPN, "$TAG notify loopback? $t")
            logEvent(
                Severity.LOW,
                "notify loopback",
                "Loopback set to: $t"
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err notify loopback? $t, ${e.message}", e)
        }
    }

    suspend fun setSystemDns(systemDns: List<String?>, cause: String = "unknown"): Boolean {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip setting system-dns ($cause)")
            logEvent(
                Severity.CRITICAL,
                "set system dns failed ($cause)",
                "cause=$cause, reason=Tunnel is not connected",
                type = EventType.DNS_FAIL
            )
            return false
        }
        // for Rethink within rethink mode, the system dns is system dns is always set to Ipn.Base
        // in go and so dns request sent to the system dns will be looped back into the tunnel
        return try {
            // TODO: system dns may be non existent; see: AppConfig#updateSystemDnsServers
            // convert list to comma separated string, as Intra expects as csv
            val sysDnsStr = systemDns.filter { it?.isNotEmpty() == true }.joinToString(",")
            // below code is commented out, add the code to set the system dns via resolver
            // val transport = Intra.newDNSProxy("ID", dnsProxy.host, dnsProxy.port.toString())
            // tunnel?.resolver?.addSystemDNS(transport)
            Logger.i(LOG_TAG_VPN, "$TAG set system dns ($cause): $sysDnsStr")
            // no need to send the dnsProxy.port for the below method, as it is not expecting port
            Intra.setSystemDNS(tunnel, sysDnsStr)
            logEvent(
                Severity.LOW,
                "set system dns ($cause)",
                "cause=$cause, dns=$sysDnsStr",
                type = EventType.DNS_SERVER_CHANGE
            )
            true
        } catch (e: Exception) { // this is not expected to happen
            Logger.e(LOG_TAG_VPN, "$TAG set system dns ($cause): could not parse: $systemDns", e)
            // remove the system dns, if it could not be set
            removeResolver(Backend.System)
            logEvent(
                Severity.HIGH,
                "set system dns failed ($cause)",
                "cause=$cause, dns=$systemDns, error=${e.message}",
                type = EventType.DNS_FAIL
            )
            false
        }
    }

    suspend fun updateLinkAndRoutes(
        tunFd: Long,
        mtu: Int,
        nwMtu: Int,
        proto: Long,
        cause: String = "unknown"
    ): Boolean = updateLinkAndRoutes(mtu, nwMtu, proto, cause) { tunFd }

    suspend fun updateLinkAndRoutes(
        mtu: Int,
        nwMtu: Int,
        proto: Long,
        cause: String = "unknown",
        takeTunFd: () -> Long
    ): Boolean {
        lastTunnelError = null
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG updateLink ($cause): tunnel disconnected, returning")
            lastTunnelError = "updateLinkAndRoutes: tunnel not connected"
            logEvent(
                Severity.CRITICAL,
                "update link failed ($cause)",
                "cause=$cause, reason=Tunnel is not connected",
                type = EventType.TUN_ERROR
            )
            return false
        }

        val tunFd = takeTunFd()
        Logger.i(LOG_TAG_VPN, "$TAG updateLink ($cause) with fd(${tunFd}) mtu: $mtu, nwMtu: $nwMtu, proto: $proto")
        return try {
            tunnel.setLinkAndRoutes2(tunFd, mtu.toLong(), nwMtu.toLong(), proto)
            true
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err update tun ($cause): ${e.message}", e)
            lastTunnelError = "updateLinkAndRoutes: ${e::class.java.simpleName}: ${e.message}"
            logEvent(
                Severity.HIGH,
                "update link failed ($cause)",
                "cause=$cause, fd=$tunFd, mtu=$mtu, nwMtu=$nwMtu, proto=$proto, dupTunFd=$lastDupTunFd, error=${e.message}",
                type = EventType.TUN_ERROR
            )
            false
        }
    }

    suspend fun restartTunnel(
        tunFd: Long,
        mtu: Int,
        nwMtu: Int,
        proto: Long,
        cause: String = "unknown"
    ): Boolean = restartTunnel(mtu, nwMtu, proto, cause) { tunFd }

    suspend fun restartTunnel(
        mtu: Int,
        nwMtu: Int,
        proto: Long,
        cause: String = "unknown",
        takeTunFd: () -> Long
    ): Boolean {
        lastTunnelError = null
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG restartTunnel ($cause): tunnel is not connected, returning")
            lastTunnelError = "restartTunnel: tunnel not connected"
            logEvent(
                Severity.CRITICAL,
                "restart tunnel failed ($cause)",
                "cause=$cause, reason=Tunnel is not connected",
                type = EventType.TUN_ERROR
            )
            return false
        }

        val tunFd = takeTunFd()
        Logger.i(LOG_TAG_VPN, "$TAG restarting tunnel ($cause) with fd(${tunFd}) mtu: $mtu, nwMtu: $nwMtu, proto: $proto")
        try {
            tunnel.restart(tunFd, nwMtu.toLong(), mtu.toLong(), proto)
            return true
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG error restarting tunnel ($cause): ${e.message}", e)
            lastTunnelError = "restartTunnel: ${e::class.java.simpleName}: ${e.message}"
            logEvent(
                Severity.HIGH,
                "restart tunnel failed ($cause)",
                "cause=$cause, fd=$tunFd, mtu=$mtu, nwMtu=$nwMtu, proto=$proto, dupTunFd=$lastDupTunFd, error=${e.message}",
                type = EventType.TUN_ERROR
            )
            return false
        }
    }

    suspend fun setLinkMtu(nwMtu: Int): Boolean {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG setLinkMtu: tunnel is not connected, returning")
            logEvent(
                Severity.CRITICAL,
                "set link mtu failed",
                "Tunnel is not connected"
            )
            return false
        }

        Logger.i(LOG_TAG_VPN, "$TAG setting link mtu: $nwMtu")
        return try {
            val ok = tunnel.setLinkMtu(nwMtu.toLong())
            if (ok) {
                logEvent(Severity.LOW, "set link mtu", "Link MTU set to: $nwMtu")
            } else {
                Logger.verbose(LOG_TAG_VPN) { "$TAG set link mtu returned false" }
            }
            true
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG error setting link mtu: ${e.message}", e)
            logEvent(
                Severity.CRITICAL,
                "set link mtu failed",
                "Error: ${e.message}"
            )
            false
        }
    }

    /**
     * Updates the DOH server URL for the VPN. If Go-DoH is enabled, DNS queries will be handled in
     * Go, and will not use the Java DoH implementation. If Go-DoH is not enabled, this method has
     * no effect.
     */
    suspend fun updateTun(tunnelOptions: TunnelOptions, cause: String = "unknown"): Boolean {
        lastTunnelError = null
        // changes made in connectTunnel()
        if (!tunnel.isConnected) {
            // Adapter is closed.
            Logger.e(LOG_TAG_VPN, "$TAG updateTun ($cause): tunnel is not connected, returning")
            lastTunnelError = "updateTun: tunnel not connected"
            logEvent(
                Severity.CRITICAL,
                "update tun failed ($cause)",
                "cause=$cause, reason=Tunnel is not connected",
                type = EventType.TUN_ERROR
            )
            return false
        }

        Logger.i(LOG_TAG_VPN, "$TAG received update tun ($cause) with opts: $tunnelOptions")
        // ok to init again, as updateTun is called to handle edge cases
        initResolverProxiesPcap(tunnelOptions, cause = "updateTun:$cause", logSummary = false)
        setTunMode(tunnelOptions, cause = "updateTun:$cause", logSuccess = false)
        val connected = tunnel.isConnected
        if (!connected) {
            lastTunnelError = "updateTun: tunnel disconnected after init"
            logEvent(
                Severity.HIGH,
                "update tun failed ($cause)",
                "cause=$cause, connected=false, dnsMode=${tunnelOptions.tunDnsMode}, fwMode=${tunnelOptions.tunFirewallMode}, proxyMode=${tunnelOptions.tunProxyMode}, ptMode=${tunnelOptions.ptMode}",
                type = EventType.TUN_ERROR
            )
        }
        return connected
    }

    suspend fun setDnsAlg(cause: String = "unknown") {
        // set translate to false for dns mode (regardless of setting in dns screen),
        // since apps cannot understand alg ips
        val braveMode = appConfig.getBraveMode()
        if (braveMode.isDnsMode()) {
            Logger.i(LOG_TAG_VPN, "$TAG dns mode, set translate to false ($cause)")
            getResolver()?.translate(false, false)
            logEvent(
                Severity.LOW,
                "set dns alg ($cause)",
                "cause=$cause, enableDnsAlg=false, splitDns=false, dnsMode=${braveMode.name}",
                type = EventType.DNS_SERVER_CHANGE
            )
            return
        }

        val enableAlg = persistentState.enableDnsAlg
        val splitDns = persistentState.splitDns
        Logger.i(LOG_TAG_VPN, "$TAG set dns alg ($cause): $enableAlg, split dns: $splitDns")
        getResolver()?.translate(enableAlg, splitDns)
        logEvent(
            Severity.LOW,
            "set dns alg ($cause)",
            "cause=$cause, enableDnsAlg=$enableAlg, splitDns=$splitDns, dnsMode=${braveMode.name}",
            type = EventType.DNS_SERVER_CHANGE
        )
    }

    suspend fun peekTrace(cid: String): String {
        return try {
            val logs = String(Intra.peekTrace(cid), Charsets.UTF_8)
            // unlike extractLogs (destructive), peekTrace keeps logs in firestack
            Logger.i(LOG_TAG_VPN, "$TAG logs for $cid: $logs")
            logs
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err fetching logs: ${e.message}", e)
            ""
        }
    }

    suspend fun getAllTraceLogsAsBytes(): ByteArray? {
        return try {
            Intra.traces()
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err fetching trace bytes: ${e.message}", e)
            null
        }
    }

    companion object {

        private const val TAG = "TunAdapter;"

        // a key of our own engine: it never connects this vpn without the one in between
        private const val NEEDS_HOP = "hop=required\n"

        // go-side remote service status values; null handle means gone/unknown (stopped)
        const val SVC_OK = Backend.SOK
        const val SVC_STOPPED = Backend.SOP
        const val SVC_END = Backend.END

        fun isRemoteServiceStopped(status: Int?): Boolean {
            return status == SVC_STOPPED || status == SVC_END
        }

        // server key of the proxies for guests, see [GoVpnAdapter.startGuestProxy]
        private const val GUEST_SERVER_KEY = "guest"

        // firestack Start() binds synchronously; one short check catches immediate goroutine exits
        private const val LISTEN_CHECK_ATTEMPTS = 1
        private const val LISTEN_CHECK_INTERVAL_MS = 50L

        @Volatile
        var lastDupTunFd: Boolean? = null
            private set

        suspend fun configureTunFdDuplication(dup: Boolean) {
            val previousMode = Settings.dupTunFd(dup)
            lastDupTunFd = dup
            Logger.i(LOG_TAG_VPN, "$TAG dup tunnel fd mode: $dup (previous: $previousMode)")
        }

        // max time to wait for one proxy check.
        private const val PROBE_TIMEOUT_MS = 5_000L

        // if the default dns is set to none then no need to set the system dns as default,
        // set it as empty or null, which was the behaviour before v055a
        private const val SKIP_DEFAULT_DNS_ON_INIT = true

        // on system dns changes, set the system dns if default dns is none and loopback is true
        private const val SET_SYS_DNS_AS_DEFAULT_IFF_LOOPBACK = true

        fun getIpString(context: Context?, url: String?): String {
            if (url.isNullOrEmpty()) return ""

            val res: Resources? = context?.resources
            val urls: Array<out String>? = res?.getStringArray(R.array.urls)
            val ips: Array<out String>? = res?.getStringArray(R.array.ips)
            if (urls == null) return ""
            for (i in urls.indices) {
                // either the url is a substring of urls[i] or urls[i] is a substring of url
                if ((url.contains(urls[i])) || (urls[i].contains(url))) {
                    if (ips != null) return ips[i]
                }
            }
            return ""
        }

        fun replaceHostWithIp(url: String, ips: String): String {
            val firstIp = ips.split(",").firstOrNull()?.trim().orEmpty()
            if (firstIp.isEmpty()) return url
            return try {
                val uri = URI(url)
                val scheme = uri.scheme ?: return url
                val host = uri.host
                if (host.isNullOrEmpty()) return url
                val portPart = if (uri.port > 0) ":${uri.port}" else ""
                val path = uri.rawPath.orEmpty()
                val query = uri.rawQuery?.let { "?$it" }.orEmpty()
                val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
                val ipHost = if (firstIp.contains(":")) "[$firstIp]" else firstIp
                "$scheme://$ipHost$portPart$path$query$fragment"
            } catch (e: Exception) {
                url
            }
        }

        fun setLogLevel(l1: Int, l2: Int = Logger.uiLogLevel.toInt(), includeFileTrace: Boolean) {
            // 0 - very verbose, 1 - verbose, 2 - debug, 3 - info, 4 - warn, 5 - error, 6 - stacktrace, 7 - user, 8 - none
            // from UI, if none is selected, set the log level to 7 (user), usr will send only
            // user notifications
            // there is no user level shown in UI, so if the user selects none, set the log level
            // to 8 (none)
            val goLogLevel = if (l1 == 7) 8 else l1
            val consoleLogLevel = if (l2 == 7) 8 else l2
            // depth to include the file trace, 9 - max, 0 - min
            val depth = if (includeFileTrace) 9 else 0
            Intra.logLevel(goLogLevel, consoleLogLevel, depth)
            //Intra.logLevel(goLogLevel, consoleLogLevel)
            Logger.i(LOG_TAG_VPN, "$TAG set go-log level: $l1, $l2, $depth")
        }

        suspend fun printStack(): String {
            // where=0: stdout, where=1: console (no bytes returned by Go),
            // any other value: returns goroutine stacks as bytes.
            val where = 2
            return withContext(Dispatchers.IO) {
                try {
                    val bytes = Intra.printStack(where)
                    if (bytes == null || bytes.isEmpty()) {
                        Logger.w(LOG_TAG_VPN, "$TAG print stack: null or empty")
                        return@withContext ""
                    }
                    // The buffer may be zero-padded at the tail; trim trailing null bytes.
                    val end = bytes.indexOfLast { it != 0.toByte() }
                    if (end < 0) {
                        Logger.w(LOG_TAG_VPN, "$TAG print stack: buffer entirely zero-padded")
                        return@withContext ""
                    }
                    val content = bytes.copyOfRange(0, end + 1)
                    Logger.i(LOG_TAG_VPN, "$TAG print stack: ${content.size} bytes (buffer=${bytes.size})")
                    String(content, Charsets.UTF_8)
                } catch (e: Exception) {
                    Logger.e(LOG_TAG_VPN, "$TAG err print stack: ${e.message}")
                    ""
                }
            }
        }

        fun getGoMetrics(): GoMetrics? {
            return try {
                val stat = Intra.goMet()
                Logger.i(LOG_TAG_VPN, "$TAG net stat: $stat")
                stat
            } catch (e: Exception) {
                Logger.e(LOG_TAG_VPN, "$TAG err getting net stat: ${e.message}")
                null
            }
        }
    }

    suspend fun p50(id: String): Long {
        try {
            val transport = getResolver()?.get(id)
            return transport?.p50() ?: -1L
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err p50($id): ${e.message}")
        }
        return -1L
    }

    private suspend fun getResolver(): DNSResolver? {
        try {
            if (!tunnel.isConnected) {
                Logger.i(LOG_TAG_VPN, "$TAG no tunnel, skip get resolver")
                return null
            }
            return tunnel.resolver
        } catch (e: Exception) {
            Logger.crash(LOG_TAG_VPN, "$TAG err get resolver: ${e.message}", e)
        }
        return null
    }

    private suspend fun getProxies(): Proxies? {
        try {
            if (!tunnel.isConnected) {
                Logger.w(LOG_TAG_VPN, "$TAG no tunnel, skip get proxies")
                return null
            }
            val px = tunnel.proxies
            return px
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err get proxies: ${e.message}", e)
        }
        return null
    }

    private suspend fun enableWgSearchDomains() {
        try {
            if (!tunnel.isConnected) {
                Logger.w(LOG_TAG_VPN, "$TAG no tunnel, skip wg search domain setting")
                return
            }
            val enabled = true
            Intra.wireGuardSearchDomains(enabled)
            logEvent(Severity.LOW, "set wg search domain", "Set wg search domain to $enabled")
        } catch (_: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err setting wg search domain setting")
        }
    }

    suspend fun hasProxy(id: String): Boolean {
        if (!tunnel.isConnected) {
            Logger.i(LOG_TAG_VPN, "$TAG no tunnel, skip has proxy")
            return false
        }
        try {
            return getProxies()?.hasProxy(id) == true
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err has proxy($id): ${e.message}")
        }
        return false
    }

    suspend fun getSupportedIpVersion(proxyId: String): Pair<Boolean, Boolean> {
        try {
            val router =
                getProxies()?.getProxy(proxyId)?.router() ?: return Pair(false, false)
            val has4 = router.iP4()
            val has6 = router.iP6()
            Logger.debug(LOG_TAG_VPN) { "$TAG supported ip version($proxyId): has4? $has4, has6? $has6" }
            return Pair(has4, has6)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err supported ip version($proxyId): ${e.message}")
        }
        return Pair(false, false)
    }

    suspend fun isSplitTunnelProxy(proxyId: String, pair: Pair<Boolean, Boolean>): Boolean {
        return try {
            val router = getProxies()?.getProxy(proxyId)?.router() ?: return false
            // if the router contains 0.0.0.0, then it is not split tunnel for ipv4
            // if the router contains ::, then it is not split tunnel for ipv6
            val res: Boolean =
                if (pair.first && pair.second) {
                    // if the pair is true, check for both ipv4 and ipv6
                    !router.contains("isSplitTunnelProxy", UNSPECIFIED_IP_IPV4) || !router.contains(
                        "isSplitTunnelProxy", UNSPECIFIED_IP_IPV6
                    )
                } else if (pair.first) {
                    !router.contains("isSplitTunnelProxy", UNSPECIFIED_IP_IPV4)
                } else if (pair.second) {
                    !router.contains("isSplitTunnelProxy", UNSPECIFIED_IP_IPV6)
                } else {
                    false
                }

            Logger.d(
                LOG_TAG_VPN,
                "$TAG split tunnel proxy($proxyId): ipv4? ${pair.first}, ipv6? ${pair.second}, res? $res"
            )
            res
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err isSplitTunnelProxy($proxyId): ${e.message}")
            false
        }
    }

    suspend fun initiateWgPing(proxyId: String) {
        try {
            val res = getProxies()?.getProxy(proxyId)?.ping()
            Logger.i(LOG_TAG_VPN, "$TAG initiateWgPing($proxyId): $res")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err initiateWgPing($proxyId): ${e.message}")
        }
    }

    /**
     * checks wg proxies to determine v4/v6 availability.
     * failed check disables that ip version. MTU is taken from the proxy router.
     */
    suspend fun proxyReaches(): BraveVPNService.OverlayNetworks {
        if (!tunnel.isConnected) {
            Logger.i(LOG_TAG_VPN, "$TAG no tunnel, skip proxy connectivity checks")
            return BraveVPNService.OverlayNetworks()
        }

        val mtu = try {
            getProxies()?.router()?.mtu()?.toInt() ?: Int.MAX_VALUE
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err proxy mtu: ${e.message}")
            Int.MAX_VALUE
        }

        val proxies = WireguardManager.getActiveConfigs().map { ID_WG_BASE + it.getId() }

        if (proxies.isEmpty()) {
            Logger.i(LOG_TAG_VPN, "$TAG no wg proxies active, fail open")
            return BraveVPNService.OverlayNetworks(failOpen = true, mtu = mtu)
        }

        val v4Ips = persistentState.pingv4Ips
        val v6Ips = persistentState.pingv6Ips

        return try {
            val results = coroutineScope {
                proxies.map { id ->
                    async(Dispatchers.IO) { Pair(id, reachesPerFamily(id, v4Ips, v6Ips)) }
                }.awaitAll()
            }
            val has4 = results.all { it.second.first }
            val has6 = results.all { it.second.second }
            // all proxies unreachable on both families: fail open to the underlay
            val failOpen = !has4 && !has6
            Logger.i(
                LOG_TAG_VPN,
                "$TAG proxy reaches: $results, has4? $has4, has6? $has6, failOpen? $failOpen"
            )
            BraveVPNService.OverlayNetworks(has4, has6, failOpen, mtu)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err proxy reaches: ${e.message}", e)
            BraveVPNService.OverlayNetworks(failOpen = true, mtu = mtu)
        }
    }

    /**
     * checks each proxy for v4 and v6 reachability in parallel.
     * returns false if the check fails, times out, or has no router.
     */
    private suspend fun reachesPerFamily(
        id: String,
        v4Ips: String,
        v6Ips: String
    ): Pair<Boolean, Boolean> = coroutineScope {
        val v4 = async(Dispatchers.IO) {
            probeReaches(id, v4Ips)
        }
        val v6 = async(Dispatchers.IO) {
            probeReaches(id, v6Ips)
        }
        Pair(v4.await(), v6.await())
    }

    private suspend fun probeReaches(id: String, ips: String): Boolean {
        return try {
            val router = getProxies()?.getProxy(id)?.router()
            if (router == null) {
                Logger.w(LOG_TAG_VPN, "$TAG proxy reaches($id): no router, treating unreachable")
                return false
            }
            // detach the blocking jni call so the wait (not the call) is bounded
            val call = externalScope.async(Dispatchers.IO) { router.reaches(ips) }
            val res = withTimeoutOrNull(PROBE_TIMEOUT_MS.milliseconds) { call.await() } ?: false
            Logger.i(LOG_TAG_VPN, "$TAG proxy reaches($id) for ips($ips): $res")
            res
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err proxy reaches($id): ${e.message}")
            false
        }
    }

    suspend fun onLowMemory() {
        val limitBytes: Long = persistentState.goMaxMemory
        Intra.lowMem(limitBytes)
        logEvent(Severity.MEDIUM, "set low-mem", "set memory limit to $limitBytes")
        Logger.i(LOG_TAG_VPN, "$TAG set Intra.lowMem() limit to $limitBytes")
    }

    suspend fun setDialStrategy(
        mode: Int = persistentState.dialStrategy,
        retry: Int = persistentState.retryStrategy,
        tcpKeepAlive: Boolean = persistentState.tcpKeepAlive,
        timeoutSec: Int = persistentState.dialTimeoutSec,
        bufferSize: Int = persistentState.socketBufferSizeBytes
    ) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip set dial strategy")
            logEvent(Severity.CRITICAL, "dial strategy", "cannot set dial strategy, tunnel not connected")
            return
        }
        try {
            Settings.setDialerOpts(mode, retry, bufferSize, timeoutSec, tcpKeepAlive)
            Logger.i(
                LOG_TAG_VPN,
                "$TAG set dial strategy: $mode, retry: $retry, tcpKeepAlive: $tcpKeepAlive, timeout: $timeoutSec, bufSize: $bufferSize"
            )
            logEvent(
                Severity.LOW,
                "dial strategy",
                "set dial strategy to: mode=$mode, retry=$retry, tcpKeepAlive=$tcpKeepAlive, timeout=$timeoutSec, bufSize: $bufferSize"
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err set dial strategy: ${e.message}", e)
            logEvent(Severity.HIGH, "dial strategy", "error setting dial strategy: ${e.message}")
        }
    }

    suspend fun setTransparency(eim: Boolean = persistentState.endpointIndependence) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip transparency")
            logEvent(Severity.CRITICAL, "transparency", "cannot set transparency, tunnel not connected")
            return
        }
        if (!isAtleastS()) {
            Intra.transparency(false, false)
            Logger.i(LOG_TAG_VPN, "$TAG Android version is less than S, set transparency: false")
            logEvent(Severity.LOW, "transparency", "android version < S, set transparency to false")
            return
        }
        // set both endpoint independent mapping and endpoint independent filtering
        // as a single value, as for the user is concerned, it is a single setting
        Intra.transparency(eim, eim)
        Logger.i(LOG_TAG_VPN, "$TAG set transparency: $eim")
        logEvent(Severity.LOW, "transparency", "set transparency to: $eim")
    }

    suspend fun undelegatedDomains(useSystemDns: Boolean = persistentState.useSystemDnsForUndelegatedDomains) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip undelegated domains")
            logEvent(Severity.CRITICAL, "undeletegated domains", "cannot set undelegated domains to use system dns, tunnel not connected")
            return
        }
        try {
            Intra.undelegatedDomains(useSystemDns)
            Logger.i(LOG_TAG_VPN, "$TAG undelegated domains: $useSystemDns")
            logEvent(Severity.LOW, "undelegated domains", "set undelegated domains to use system dns: $useSystemDns")
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err undelegated domains: ${e.message}", e)
            logEvent(Severity.HIGH, "undelegated domains", "error setting undelegated domains to use system dns: ${e.message}")
        }
    }

    suspend fun getWgClientInfoById(id: String): Client? {
        if (!tunnel.isConnected) {
            Logger.i(LOG_TAG_PROXY, "$TAG no tunnel, skip fetching wg client by id")
            return null
        }

        return try {
            tunnel.proxies.getProxy(id).client()
        } catch (e: Exception) {
            Logger.w(LOG_TAG_PROXY, "$TAG err get wg client info by id($id): ${e.message}")
            null
        }
    }

    /** Proxy types the remote service can expose over the local network. */
    enum class RemoteServiceType(val label: String, val proxiedLabel: String) {
        SOCKS5(Backend.SVCSOCKS5, Backend.PXSOCKS5),
        HTTP(Backend.SVCHTTP, Backend.PXHTTP);

        fun matches(serverType: String?): Boolean {
            if (serverType.isNullOrEmpty()) return false
            return serverType.equals(label, ignoreCase = true) ||
                serverType.equals(proxiedLabel, ignoreCase = true)
        }
    }

    /**
     * A proxy server for guests of [com.celzero.bravedns.service.GuestShare]. Its traffic can
     * only leave through [proxyId]: a server that was never bridged dials directly, so it is
     * bridged before it listens, and a bridged one fails when its proxy is gone.
     *
     * @return the port it listens on
     */
    suspend fun startGuestProxy(
        type: RemoteServiceType,
        config: RemoteServiceConfig,
        bindHost: String,
        proxyId: String
    ): Int? = remoteServiceMutex.withLock {
        if (!tunnel.isConnected || !config.hasAuth || !config.isValid || bindHost.isEmpty()) return@withLock null
        stopGuestProxyLocked(type)
        val sid = guestServerId(type)
        val url = config.url(if (type == RemoteServiceType.SOCKS5) "socks5" else "http", bindHost)
        if (url.isEmpty()) return@withLock null
        var port: Int? = null
        try {
            // throws when there is no such proxy
            if (getProxies()?.getProxy(proxyId) == null) return@withLock null
            val services = tunnel.services ?: return@withLock null
            val server = services.addServer(type.label, sid, url) ?: return@withLock null
            services.bridge(server.id(), proxyId)
            if (listen(server, type, config)) {
                port = boundPort(server, config.port)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err start guest proxy(${type.name}): ${redactUrlCredentials(e.message)}")
        } finally {
            if (port == null) stopGuestProxyLocked(type)
        }
        port
    }

    suspend fun stopGuestProxies() = remoteServiceMutex.withLock {
        RemoteServiceType.entries.forEach { stopGuestProxyLocked(it) }
    }

    fun areGuestProxiesRunning(): Boolean =
        RemoteServiceType.entries.all { type ->
            val server = getGuestServer(type)
            server != null && !isRemoteServiceStopped(statusOf(server))
        }

    private fun stopGuestProxyLocked(type: RemoteServiceType) {
        val server = getGuestServer(type) ?: return
        discardRemoteService(tunnel.services, server, guestServerId(type))
    }

    private fun guestServerId(type: RemoteServiceType): String = "${type.label}:$GUEST_SERVER_KEY"

    private fun getGuestServer(type: RemoteServiceType): Server? {
        if (!tunnel.isConnected) return null
        return try {
            val server = tunnel.services?.getServer(guestServerId(type)) ?: return null
            if (!type.matches(server.type())) {
                return null
            }
            server
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err get guest server(${type.name}): ${e.message}")
            null
        }
    }

    private suspend fun listen(
        server: Server,
        type: RemoteServiceType,
        config: RemoteServiceConfig
    ): Boolean {
        try {
            server.start()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val safeMsg = redactUrlCredentials(e.message)
            Logger.e(LOG_TAG_VPN, "$TAG err start remote service(${type.name}) listener: $safeMsg")
            logEvent(
                Severity.HIGH,
                "remote service start error",
                "error starting remote service(${type.name}) listener, reason: $safeMsg"
            )
            return false
        }
        repeat(LISTEN_CHECK_ATTEMPTS) {
            delay(LISTEN_CHECK_INTERVAL_MS.milliseconds)
            if (!tunnel.isConnected) return false
            // the listener reports stopped/ended at once when its port cannot be bound
            if (isRemoteServiceStopped(statusOf(server))) {
                Logger.e(LOG_TAG_VPN, "$TAG remote service(${type.name}) could not listen on port ${config.port}")
                logEvent(
                    Severity.HIGH,
                    "remote service start error",
                    "remote service(${type.name}) could not listen on port ${config.port}"
                )
                return false
            }
        }
        return true
    }

    private fun statusOf(server: Server): Int {
        return try {
            server.status()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err get remote service status: ${e.message}")
            SVC_STOPPED
        }
    }

    private fun discardRemoteService(services: Services?, server: Server?, sid: String) {
        if (sid.isEmpty()) {
            Logger.w(LOG_TAG_VPN, "$TAG cannot remove remote service without an id")
        } else {
            try {
                val removed = services?.removeServer(sid) == true
                if (!removed) Logger.w(LOG_TAG_VPN, "$TAG could not remove remote service($sid)")
            } catch (e: Exception) {
                Logger.w(LOG_TAG_VPN, "$TAG err discard remote service($sid): ${e.message}")
            }
        }
        try {
            server?.stop()
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err stop discarded remote service($sid): ${e.message}")
        }
    }

    // localAddr is authoritative once bound
    private fun boundPort(server: Server, configuredPort: Int): Int? {
        val bound = server.localAddr.orEmpty().substringAfterLast(':', "").toIntOrNull() ?: configuredPort
        return bound.takeIf { it in 1..RemoteServiceConfig.MAX_PORT }
    }

    private fun redactUrlCredentials(message: String?): String =
        message.orEmpty().replace(Regex("://[^@\\s]+@"), "://***@")

    suspend fun handleOnProxyRemoved(id: String): Boolean {
        // for now, it's enough to remove the dns transport, the hop is automatically taken
        // care in the tunnel when the proxy is removed.
        return removeResolver(id)
    }

    suspend fun setFloodWgMode() {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip set flood wg mode")
            return
        }
        try {
            Intra.floodWireGuard(persistentState.floodWireGuard)
            Logger.i(LOG_TAG_VPN, "$TAG set flood wg mode: ${persistentState.floodWireGuard}")
            logEvent(
                Severity.LOW,
                "tun: set flood wg mode",
                "Set flood wg mode to ${persistentState.floodWireGuard}"
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err set flood wg mode: ${e.message}", e)
        }
    }

    suspend fun setExperimentalWireGuardSettings(value: Boolean = persistentState.nwEngExperimentalFeatures) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip set experimental settings")
            return
        }
        try {
            // modified from overall experimental settings to only wireguard experimental settings
            Intra.experimentalWireGuard(value)
            // refresh proxies on experimental settings change (required for wireguard)
            //refreshOrReAddProxies()
            Logger.i(LOG_TAG_VPN, "$TAG set experimental settings: $value")
            logEvent(
                Severity.LOW,
                "Set experimental settings",
                "Set experimental settings to $value"
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err set experimental settings: ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "Set experimental settings failed",
                "Failed to set experimental settings to $value: ${e.message}"
            )
        }
    }

    suspend fun setAutoDialsParallel(value: Boolean = persistentState.autoDialsParallel) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip set auto dial option")
            logEvent(
                Severity.CRITICAL,
                "Set auto dials parallel failed",
                "Failed to set auto dials parallel to $value: no tunnel"
            )
            return
        }
        try {
            Settings.setAutoDialsParallel(value)
            Logger.i(LOG_TAG_VPN, "$TAG set auto dial parallel as $value")
            logEvent(
                Severity.LOW,
                "Set auto dials parallel",
                "Set auto dials parallel to $value"
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err set auto dial: ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "Set auto dials parallel failed",
                "Failed to set auto dials parallel to $value: ${e.message}"
            )
        }
    }

    suspend fun setAutoMode() {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip set auto mode")
            logEvent(
                Severity.CRITICAL,
                "Set auto mode failed",
                "Failed to set auto mode: no tunnel"
            )
            return
        }
        try {
            val retryStrategy = AntiCensorshipActivity.RetryStrategies.fromInt(persistentState.retryStrategy)
            if (retryStrategy == null) {
                Logger.w(LOG_TAG_VPN, "$TAG invalid retry strategy: ${persistentState.retryStrategy}, no-op set auto mode")
                return
            }
            val dialStrategy = AntiCensorshipActivity.DialStrategies.fromInt(persistentState.dialStrategy)
            if (dialStrategy == null) {
                Logger.w(LOG_TAG_VPN, "$TAG invalid dial strategy: ${persistentState.dialStrategy}, no-op set auto mode")
                return
            }

            // proxy + none -> remote
            // proxy + other retry -> hybrid
            // all other dial strategies -> local
            var modeName = "Settings.AutoModeLocal"
            val mode = if (dialStrategy == AntiCensorshipActivity.DialStrategies.TCP_PROXY) {
                if (retryStrategy == AntiCensorshipActivity.RetryStrategies.RETRY_NEVER) {
                    modeName = "Settings.AutoModeRemote"
                    Settings.AutoModeRemote
                } else {
                    modeName = "Settings.AutoModeHybrid"
                    Settings.AutoModeHybrid
                }
            } else {
                Settings.AutoModeLocal
            }

            Settings.setAutoMode(mode)
            Logger.i(LOG_TAG_VPN, "$TAG set auto mode: $mode")
            logEvent(
                Severity.LOW,
                "Set auto mode",
                "Set auto mode to $modeName (dial: ${dialStrategy.name}, retry: ${retryStrategy.name})"
            )
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err set auto mode: ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "Set auto mode failed",
                "Failed to set auto mode: ${e.message}"
            )
        }
    }

    suspend fun createHop(exit: String, hop: String): Pair<Boolean, String> {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG createHop; no tunnel, skip create hop")
            logEvent(
                Severity.CRITICAL,
                "Hop creation failed",
                "Failed to create hop from $exit to $hop: no tunnel"
            )
            return Pair(false, "no tunnel")
        }
        // to remove hop there is a separate method, so no need to check for empty
        if (hop.isEmpty()) {
            Logger.i(LOG_TAG_VPN, "$TAG createHop; hop is empty, returning")
            logEvent(
                Severity.MEDIUM,
                "Hop creation failed",
                "Failed to create hop from $exit to $hop: hop is empty"
            )
            return Pair(false, "hop is empty")
        }
        return try {
            Logger.i(LOG_TAG_VPN, "$TAG create hop: $exit, hop: $hop")
            tunnel.proxies.hop(hop, exit)
            logEvent(
                Severity.LOW,
                "Hop created",
                "Created hop from $exit to $hop"
            )
            Pair(true, context.getString(R.string.config_add_success_toast))
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err create hop: ${e.message}", e)
            logEvent(
                Severity.HIGH,
                "Hop creation failed",
                "Failed to create hop from $exit to $hop: ${e.message}"
            )
            Pair(false, e.message ?: "Hop creation failed")
        }
    }

    suspend fun addMultipleDnsAsPlus(cause: String = "unknown") {
        // v058, for now the hostnames are not replaced with the ips, add a user settings?
        // or enable it when firestack starts accepting urls (one with host name, another with ips)
        // firestack will decide whether to use the ip based or host name based urls
        val canReplaceHostWithIp = false
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG; smart-dns; no tunnel, skip set multi dns as plus")
            return
        }

        Logger.verbose(LOG_TAG_VPN) { "$TAG smart-dns; add multiple doh & dots" }
        // DoH endpoints
        val dohList = appConfig.getAllDefaultDoHEndpoints()
        // DoT endpoints
        val dots = appConfig.getAllDefaultDoTEndpoints()

        // the tunnel handles concurrent transport additions; fire them off without
        // awaiting completion. each job logs its own success/failure.
        dohList.forEach { doh ->
            if (!tunnel.isConnected) {
                Logger.e(LOG_TAG_VPN, "$TAG; smart-dns; no tunnel, skip set multi dns as plus")
                return
            }
            io {
                try {
                    // default transport-id(Plus), append index & individual id with this
                    val id = Backend.Plus + DOH_INDEX + doh.id

                    var (url, ips) = resolveDohUrlAndIps(doh)
                    if (ips.isEmpty()) {
                        Logger.i(LOG_TAG_VPN, "$TAG smart-dns; ips empty for $url, skip adding to plus doh")
                        return@io
                    }
                    url = if (canReplaceHostWithIp) replaceHostWithIp(url, ips) else url
                    // add replaces the existing transport with the same id if successful
                    // so no need to remove the transport before adding
                    Intra.addDoHTransport(tunnel, id, url, ips)
                    Logger.i(
                        LOG_TAG_VPN, "$TAG smart-dns; new doh: $id (${doh.dohName}), url: $url, ips: $ips"
                    )
                } catch (e: Exception) {
                    Logger.e(LOG_TAG_VPN, "$TAG smart-dns; err add DoH: ${e.message}", e)
                    logEvent(
                        Severity.CRITICAL,
                        "Smart DNS transports added",
                        "cause=$cause, Error adding DoH transports to Plus: ${e.message}",
                        type = EventType.DNS_FAIL
                    )
                }
            }
        }

        // DoT endpoints
        dots.forEach { dot ->
            if (!tunnel.isConnected) {
                Logger.e(LOG_TAG_VPN, "$TAG; smart-dns; no tunnel, skip set multi dns as plus")
                return
            }
            io {
                var url: String? = null
                try {
                    // default transport-id(Plus), append index & individual id with this
                    val id = Backend.Plus + DOT_INDEX + dot.id
                    val (resolvedUrl, ips) = resolveDotUrlAndIps(dot)
                    url = resolvedUrl
                    if (ips.isEmpty()) {
                        Logger.i(LOG_TAG_VPN, "$TAG smart-dns; ips empty for $url, skip adding")
                        return@io
                    }
                    // add replaces the existing transport with the same id if successful
                    // so no need to remove the transport before adding
                    Intra.addDoTTransport(tunnel, id, url, ips)
                    Logger.i(LOG_TAG_VPN, "$TAG smart-dns; new dot: $id (${dot.name}), url: $url, ips: $ips")
                } catch (e: Exception) {
                    Logger.e(LOG_TAG_VPN, "$TAG smart-dns; dot failure, url: $url", e)
                    logEvent(
                        Severity.CRITICAL,
                        "Smart DNS transports added",
                        "cause=$cause, Error adding DoT transports to Plus: ${e.message}",
                        type = EventType.DNS_FAIL
                    )
                }
            }
        }

        logEvent(
            Severity.LOW,
            "Smart DNS transports added",
            "cause=$cause, Initiated ${dohList.size} DoH and ${dots.size} DoT transports to Plus",
            type = EventType.DNS_SERVER_CHANGE
        )
        Logger.verbose(LOG_TAG_VPN) { "$TAG smart-dns; done" }
    }

    suspend fun getPlusResolvers(): List<String> {
        if (!tunnel.isConnected) {
            Logger.i(LOG_TAG_VPN, "$TAG no tunnel, skip get plus resolvers")
            return emptyList()
        }
        return try {
            val plusResolvers = getResolver()?.getMult(Backend.Plus)
            val resolvers = plusResolvers?.liveTransports()?.split(",")?.map { it.trim() }
            Logger.i(LOG_TAG_VPN, "$TAG plus resolvers: $resolvers")
            resolvers ?: emptyList()
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err get plus resolvers: ${e.message}")
            emptyList()
        }
    }

    suspend fun getPlusTransportById(id: String): DNSTransport? {
        if (!tunnel.isConnected) {
            Logger.w(LOG_TAG_VPN, "$TAG no tunnel, skip get plus transport by id")
            return null
        }
        return try {
            val transport = tunnel.resolver.getMult(Backend.Plus).get(id)
            Logger.debug(LOG_TAG_VPN) { "$TAG get plus transport by id($id): ${transport.addr}" }
            transport
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "$TAG err get plus transport by id($id): ${e.message}")
            null
        }
    }

    fun performConnectivityCheck(controller: Controller, id: String, addrPort: String): Boolean {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip connectivity check")
            return false
        }
        try {
            val dummyAddrPort = "10.111.222.10:53"
            val router = Intra.controlledRouter(controller, id, dummyAddrPort)
            val res = router.reaches(addrPort)
            Logger.i(LOG_TAG_VPN, "$TAG connectivity check, id($id) for addrPort($addrPort): $res")
            return res
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err; connectivity check: ${e.message}", e)
        }
        return false
    }

    fun performAutoConnectivityCheck(controller: Controller, id: String, mode: String): Boolean {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip auto connectivity check")
            return false
        }
        try {
            val dummyAddrPort = "10.111.222.11:53"
            val router = Intra.controlledRouter(controller, id, dummyAddrPort)
            val res = router.reaches(mode)
            Logger.i(LOG_TAG_VPN, "$TAG auto connectivity check, id($id) for mode($mode): $res")
            return res
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err; auto connectivity check: ${e.message}")
        }
        return false
    }

    private fun defaultPlusFilter() =
        if (BuildConfig.AD_BLOCKING) Settings.PlusFilterAdblock else Settings.PlusFilterSecurity

    suspend fun setPlusStrategy() {
        if (appConfig.getDnsType().isSmartDns()) {
            val chosenSmartDns = appConfig.getSelectedSmartDnsEndpoint()
            if (chosenSmartDns == null) {
                Settings.setPlusStrategy(Settings.PlusOrderFastest, defaultPlusFilter())
                Logger.w(LOG_TAG_VPN, "$TAG no smart dns endpoint selected, using default")
            } else {
                val mode = SmartDnsMode.getTunMode(chosenSmartDns.dnsMode)
                Settings.setPlusStrategy(Settings.PlusOrderFastest, mode)
                Logger.i(LOG_TAG_VPN, "$TAG smart dns endpoint selected: $chosenSmartDns, mode: $mode")
            }
        } else {
            Settings.setPlusStrategy(Settings.PlusOrderFastest, defaultPlusFilter())
            Logger.i(LOG_TAG_VPN, "$TAG not smart dns, using default")
        }
    }

    fun tunMtu(): Int {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip tun mtu")
            return 0
        }
        return try {
            val mtu = tunnel.mtu()
            Logger.i(LOG_TAG_VPN, "$TAG tun mtu: $mtu")
            mtu
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err tun mtu: ${e.message}", e)
            0
        }
    }

    fun crashTun(type: Long) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip crash tun")
            return
        }
        try {
            // 0: default, 1: don't panic
            // 0: will crash, gowtf
            // 1: won't crash, send it to console
            // 2: will crash, send it to console
            val afterMs = 1000L
            Intra.crash(type, afterMs)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err crash tun: ${e.message}", e)
        }
    }

    suspend fun memProfile(filepath: String) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip mem profiler")
            return
        }
        try {
            // int, string => int: granularity 0: no granularity, 1: more detailed
            Intra.memProfile(1, filepath)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err mem profiler: ${e.message}", e)
        }
        return
    }

    suspend fun cpuProfile(filepath: String) {
        if (!tunnel.isConnected) {
            Logger.e(LOG_TAG_VPN, "$TAG no tunnel, skip mem profiler")
            return
        }
        try {
            // string filepath, string flightrecodered path, int granularity 0: no granularity,
            // 1: more detailed
            // for now, the flight recorder is set to empty
            Intra.cpuProfile(filepath, "", 1)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_VPN, "$TAG err mem profiler: ${e.message}", e)
        }
        return
    }

    private fun logEvent(
        severity: Severity,
        msg: String,
        details: String,
        type: EventType = EventType.TUN_UPDATE
    ) {
        eventLogger.log(type, severity, msg, EventSource.VPN, false, details)
    }

    private fun ui(f: suspend () -> Unit) {
        externalScope.launch(Dispatchers.Main) { f() }
    }

    private fun io(f: suspend () -> Unit) {
        externalScope.launch(Dispatchers.IO) { f() }
    }
}
