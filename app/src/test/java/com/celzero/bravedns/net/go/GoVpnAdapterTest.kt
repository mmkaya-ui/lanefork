// Changed for Lanefork in 2026, see NOTICE.
/*
 * Copyright 2026 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 */
package com.celzero.bravedns.net.go

import com.celzero.bravedns.wireguard.WgHopManager
import com.celzero.bravedns.database.WgHopMap
import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.DoHEndpoint
import com.celzero.bravedns.database.DoTEndpoint
import com.celzero.bravedns.database.ConnectionTrackerRepository
import com.celzero.bravedns.database.EventSource
import com.celzero.bravedns.database.EventType
import com.celzero.bravedns.database.ProxyEndpoint
import com.celzero.bravedns.database.Severity
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.service.BraveVPNService
import com.celzero.bravedns.service.EventLogger
import com.celzero.bravedns.service.GlobalProxyHandler
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.ProxyManager
import com.celzero.bravedns.service.WireguardManager
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.DNSResolver
import com.celzero.firestack.backend.DNSTransport
import com.celzero.firestack.backend.Proxies
import com.celzero.firestack.backend.Proxy
import com.celzero.firestack.backend.Router
import com.celzero.firestack.backend.Server
import com.celzero.firestack.backend.Services
import com.celzero.firestack.intra.Bridge
import com.celzero.firestack.intra.Tunnel
import io.mockk.Runs
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.test.KoinTest
import org.objenesis.ObjenesisStd
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GoVpnAdapterTest : KoinTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val dispatcher = StandardTestDispatcher()

    private val V4_PROBE_IPS = "216.239.32.27"
    private val V6_PROBE_IPS = "2001:4860:4802:32::1b"

    private lateinit var context: Context
    private lateinit var persistentState: PersistentState
    private lateinit var appConfig: AppConfig
    private lateinit var connTracker: ConnectionTrackerRepository
    private lateinit var eventLogger: EventLogger

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)

        context = RuntimeEnvironment.getApplication()
        persistentState = mockk(relaxed = true)
        appConfig = mockk(relaxed = true)
        connTracker = mockk(relaxed = true)
        eventLogger = mockk(relaxed = true)

        every { eventLogger.log(any(), any(), any(), any(), any(), any()) } just Runs
        every { appConfig.getPcapFilePath() } returns ""
        every { appConfig.getDnsType() } returns AppConfig.DnsType.DOH
        every { appConfig.isSmartDnsEnabled() } returns false

        // no-op: delegates are injected directly in newAdapter()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
        clearAllMocks()
    }

    private fun tunnelOptions(
        dnsMode: AppConfig.TunDnsMode = AppConfig.TunDnsMode.NONE,
        firewallMode: AppConfig.TunFirewallMode = AppConfig.TunFirewallMode.NONE,
        proxyMode: AppConfig.TunProxyMode = AppConfig.TunProxyMode.NONE,
        ptMode: AppConfig.ProtoTranslationMode = AppConfig.ProtoTranslationMode.PTMODEAUTO,
        bridge: Bridge = mockk(relaxed = true),
        defaultDns: String = "",
        fakeDns: String = ""
    ): AppConfig.TunnelOptions {
        return AppConfig.TunnelOptions(
            tunDnsMode = dnsMode,
            tunFirewallMode = firewallMode,
            tunProxyMode = proxyMode,
            ptMode = ptMode,
            bridge = bridge,
            defaultDns = defaultDns,
            fakeDns = fakeDns
        )
    }

    private fun newAdapter(tunnel: Tunnel): GoVpnAdapter {
        val adapter = ObjenesisStd().newInstance(GoVpnAdapter::class.java)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        // Manually wire Koin-injected lazy delegates since constructor is bypassed.
        GoVpnAdapter::class.java.getDeclaredField("persistentState\$delegate").apply {
            isAccessible = true
            set(adapter, lazy { persistentState })
        }
        GoVpnAdapter::class.java.getDeclaredField("appConfig\$delegate").apply {
            isAccessible = true
            set(adapter, lazy { appConfig })
        }
        GoVpnAdapter::class.java.getDeclaredField("connTrackerDb\$delegate").apply {
            isAccessible = true
            set(adapter, lazy { connTracker })
        }
        GoVpnAdapter::class.java.getDeclaredField("eventLogger\$delegate").apply {
            isAccessible = true
            set(adapter, lazy { eventLogger })
        }

        GoVpnAdapter::class.java.getDeclaredField("context").apply {
            isAccessible = true
            set(adapter, context)
        }
        GoVpnAdapter::class.java.getDeclaredField("externalScope").apply {
            isAccessible = true
            set(adapter, scope)
        }
        GoVpnAdapter::class.java.getDeclaredField("tunnel").apply {
            isAccessible = true
            set(adapter, tunnel)
        }
        GoVpnAdapter::class.java.getDeclaredField("customProxyMutex").apply {
            isAccessible = true
            set(adapter, kotlinx.coroutines.sync.Mutex())
        }
        GoVpnAdapter::class.java.getDeclaredField("remoteServiceMutex").apply {
            isAccessible = true
            set(adapter, kotlinx.coroutines.sync.Mutex())
        }

        return adapter
    }

    private fun listenerAdapter(
        tunnel: Tunnel = mockk(relaxed = true)
    ): Triple<GoVpnAdapter, Services, Server> {
        val services = mockk<Services>(relaxed = true)
        val server = mockk<Server>(relaxed = true)
        val proxies = mockk<Proxies>(relaxed = true)
        val registered = mutableMapOf<String, Server>()
        val registeredTypes = mutableMapOf<String, String>()
        every { tunnel.isConnected } returns true
        every { tunnel.services } returns services
        every { tunnel.proxies } returns proxies
        every { services.addServer(any(), any(), any()) } answers {
            val svcType = firstArg<String>()
            val id = secondArg<String>()
            val entry = if (registered.isEmpty()) {
                server
            } else {
                mockk<Server>(relaxed = true) {
                    every { id() } returns id
                    every { type() } answers { registeredTypes[id] ?: svcType }
                    every { addr } returns if (svcType == Backend.SVCHTTP) ":8080" else ":1080"
                    every { localAddr } returns ""
                    every { status() } returns GoVpnAdapter.SVC_OK
                }
            }
            every { entry.id() } returns id
            every { entry.type() } answers { registeredTypes[id] ?: svcType }
            registeredTypes[id] = svcType
            registered[id] = entry
            entry
        }
        every { services.bridge(any(), any()) } answers {
            val sid = firstArg<String>()
            val pid = secondArg<String>()
            val currentType = registeredTypes[sid] ?: ""
            registeredTypes[sid] = when {
                pid.isNotEmpty() &&
                    (currentType == Backend.SVCSOCKS5 || currentType == Backend.PXSOCKS5) ->
                    Backend.PXSOCKS5
                pid.isNotEmpty() &&
                    (currentType == Backend.SVCHTTP || currentType == Backend.PXHTTP) ->
                    Backend.PXHTTP
                pid.isEmpty() && currentType == Backend.PXSOCKS5 -> Backend.SVCSOCKS5
                pid.isEmpty() && currentType == Backend.PXHTTP -> Backend.SVCHTTP
                else -> currentType
            }
        }
        every { services.getServer(any()) } answers { registered[firstArg()] }
        every { services.removeServer(any()) } answers {
            val id = firstArg<String>()
            registeredTypes.remove(id)
            registered.remove(id) != null
        }
        every { services.removeAll() } answers {
            registeredTypes.clear()
            registered.clear()
        }
        every { server.id() } returns Backend.SVCSOCKS5
        every { server.type() } answers { registeredTypes[Backend.SVCSOCKS5] ?: Backend.SVCSOCKS5 }
        every { server.addr } returns ":1080"
        every { server.status() } returns GoVpnAdapter.SVC_OK
        return Triple(newAdapter(tunnel), services, server)
    }

    private fun guest(name: String = "guest", pass: String = "secret") = RemoteServiceConfig(port = 1080, userName = name, password = pass)

    @Test
    fun `guest proxy is bridged to its vpn before it listens`() = runTest {
        val (adapter, services, server) = listenerAdapter()

        val port = async { adapter.startGuestProxy(GoVpnAdapter.RemoteServiceType.SOCKS5, guest(), "192.168.43.1", "wg3") }
        advanceUntilIdle()

        assertEquals(1080, port.await())
        verifyOrder {
            services.addServer(Backend.SVCSOCKS5, any(), "socks5://guest:secret@192.168.43.1:1080")
            services.bridge(any(), "wg3")
            server.start()
        }
    }

    @Test
    fun `guest proxy never starts without a password or for a missing vpn`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        val (adapter, services, server) = listenerAdapter(tunnel)

        assertNull(adapter.startGuestProxy(GoVpnAdapter.RemoteServiceType.HTTP, guest(pass = ""), "192.168.43.1", "wg3"))
        assertNull(adapter.startGuestProxy(GoVpnAdapter.RemoteServiceType.HTTP, guest(), "", "wg3"))
        val proxies = tunnel.proxies
        every { proxies.getProxy("wg9") } throws IllegalStateException("no such proxy")
        assertNull(adapter.startGuestProxy(GoVpnAdapter.RemoteServiceType.HTTP, guest(), "192.168.43.1", "wg9"))

        verify(exactly = 0) { services.addServer(any(), any(), any()) }
        verify(exactly = 0) { server.start() }
    }

    @Test
    fun `guest proxy that cannot be bridged or cannot listen is removed again`() = runTest {
        for (failure in listOf("bridge", "start", "status")) {
            val (adapter, services, server) = listenerAdapter()
            when (failure) {
                "bridge" -> every { services.bridge(any(), any()) } throws IllegalStateException("no bridge")
                "start" -> every { server.start() } throws IllegalStateException("port in use")
                else -> every { server.status() } returns GoVpnAdapter.SVC_STOPPED
            }

            val port = async { adapter.startGuestProxy(GoVpnAdapter.RemoteServiceType.SOCKS5, guest(), "192.168.43.1", "wg3") }
            advanceUntilIdle()

            assertNull(failure, port.await())
            verify(exactly = 1) { services.removeServer(any()) }
            if (failure == "bridge") verify(exactly = 0) { server.start() }
        }
    }

    private fun constructSocks5ViaReflection(target: Any): String {
        val m = target::class.java.declaredMethods.first { it.name == "constructSocks5ProxyUrl" }
        m.isAccessible = true
        return m.invoke(target, "u@ser", "p a:ss", "127.0.0.1", 9050) as String
    }

    @Test
    fun `hasTunnel returns tunnel state`() {
        val connectedTunnel = mockk<Tunnel>(relaxed = true)
        every { connectedTunnel.isConnected } returns true

        val disconnectedTunnel = mockk<Tunnel>(relaxed = true)
        every { disconnectedTunnel.isConnected } returns false

        assertTrue(newAdapter(connectedTunnel).hasTunnel())
        assertFalse(newAdapter(disconnectedTunnel).hasTunnel())
    }

    @Test
    fun `setPcapMode skips when file path is invalid`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true
        val adapter = newAdapter(tunnel)

        adapter.setPcapMode("/definitely/does/not/exist/file.pcap")

        verify(exactly = 0) { tunnel.setPcap(any()) }
    }

    @Test
    fun `setPcapMode sets pcap when file exists`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true
        val adapter = newAdapter(tunnel)

        val file = File.createTempFile("pcap", ".tmp")
        file.setWritable(true)

        adapter.setPcapMode(file.absolutePath)

        verify(exactly = 1) { tunnel.setPcap(file.absolutePath) }
        assertTrue(file.delete())
    }

    @Test
    fun `constructSocks5ProxyUrl encodes credentials`() {
        val tunnel = mockk<Tunnel>(relaxed = true)
        val adapter = newAdapter(tunnel)

        val out = constructSocks5ViaReflection(adapter)

        assertEquals("socks5://u%40ser:p%20a%3Ass@127.0.0.1:9050", out)
    }

    @Test
    fun `getDnsStatus returns null when selected transport id does not match`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true

        val resolver = mockk<DNSResolver>(relaxed = true)
        val transport = mockk<DNSTransport>(relaxed = true)
        every { tunnel.resolver } returns resolver
        every { resolver.get("wanted") } returns transport
        every { transport.id() } returns "other"

        val adapter = newAdapter(tunnel)

        val status = adapter.getDnsStatus("wanted")

        assertNull(status)
    }

    @Test
    fun `getSupportedIpVersion returns router capabilities`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true

        val proxies = mockk<Proxies>(relaxed = true)
        val proxy = mockk<Proxy>(relaxed = true)
        val router = mockk<Router>(relaxed = true)

        every { tunnel.proxies } returns proxies
        every { proxies.getProxy("wg1") } returns proxy
        every { proxy.router() } returns router
        every { router.iP4() } returns true
        every { router.iP6() } returns false

        val adapter = newAdapter(tunnel)

        val pair = adapter.getSupportedIpVersion("wg1")

        assertEquals(Pair(true, false), pair)
    }

    private fun stubWgAndRpnConfigs(wgIds: List<Int>, rpnActive: Boolean) {
        val wgConfigs = wgIds.map { id ->
            val config = mockk<com.celzero.bravedns.wireguard.Config>()
            every { config.getId() } returns id
            config
        }
        mockkObject(WireguardManager)
        every { WireguardManager.getActiveConfigs() } returns wgConfigs
    }

    private fun stubWgRouter(proxies: Proxies, id: String, has4: Boolean, has6: Boolean): Router {
        val proxy = mockk<Proxy>(relaxed = true)
        val router = mockk<Router>(relaxed = true)
        every { proxies.getProxy("wg$id") } returns proxy
        every { proxy.router() } returns router
        every { router.reaches(V4_PROBE_IPS) } returns has4
        every { router.reaches(V6_PROBE_IPS) } returns has6
        return router
    }

    @Test
    fun `proxyReaches ands per-proxy reachability and sources mtu from the aggregate router`() =
        runTest {
            val tunnel = mockk<Tunnel>(relaxed = true)
            every { tunnel.isConnected } returns true

            val proxies = mockk<Proxies>(relaxed = true)
            val aggRouter = mockk<Router>(relaxed = true)
            every { tunnel.proxies } returns proxies
            every { proxies.router() } returns aggRouter
            every { aggRouter.mtu() } returns 1380L

            stubWgRouter(proxies, "1", has4 = true, has6 = true)
            stubWgRouter(proxies, "2", has4 = true, has6 = true)
            stubWgAndRpnConfigs(listOf(1, 2), rpnActive = false)

            every { persistentState.pingv4Ips } returns V4_PROBE_IPS
            every { persistentState.pingv6Ips } returns V6_PROBE_IPS

            val adapter = newAdapter(tunnel)

            val net = adapter.proxyReaches()

            assertEquals(BraveVPNService.OverlayNetworks(true, true, false, 1380), net)
        }

    @Test
    fun `proxyReaches reports no ipv6 when one proxy lacks it`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true

        val proxies = mockk<Proxies>(relaxed = true)
        val aggRouter = mockk<Router>(relaxed = true)
        every { tunnel.proxies } returns proxies
        every { proxies.router() } returns aggRouter
        every { aggRouter.mtu() } returns 1380L

        stubWgRouter(proxies, "1", has4 = true, has6 = true)
        stubWgRouter(proxies, "2", has4 = true, has6 = false)
        stubWgAndRpnConfigs(listOf(1, 2), rpnActive = false)

        every { persistentState.pingv4Ips } returns V4_PROBE_IPS
        every { persistentState.pingv6Ips } returns V6_PROBE_IPS

        val adapter = newAdapter(tunnel)

        val net = adapter.proxyReaches()

        assertEquals(BraveVPNService.OverlayNetworks(true, false, false, 1380), net)
    }

    @Test
    fun `proxyReaches fails open when no wg or rpn proxies are active`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true

        val proxies = mockk<Proxies>(relaxed = true)
        val aggRouter = mockk<Router>(relaxed = true)
        every { tunnel.proxies } returns proxies
        every { proxies.router() } returns aggRouter
        every { aggRouter.mtu() } returns 1380L

        stubWgAndRpnConfigs(emptyList(), rpnActive = false)

        val adapter = newAdapter(tunnel)

        val net = adapter.proxyReaches()

        assertEquals(BraveVPNService.OverlayNetworks(false, false, true, 1380), net)
    }

    @Test
    fun `proxyReaches treats probe errors and missing routers as unreachable`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true

        val proxies = mockk<Proxies>(relaxed = true)
        val aggRouter = mockk<Router>(relaxed = true)
        every { tunnel.proxies } returns proxies
        every { proxies.router() } returns aggRouter
        every { aggRouter.mtu() } returns 1380L

        // proxy 1: router throws on every probe; proxy 2: missing from the tunnel
        val proxy1 = mockk<Proxy>(relaxed = true)
        val router1 = mockk<Router>(relaxed = true)
        every { proxies.getProxy("wg1") } returns proxy1
        every { proxy1.router() } returns router1
        every { router1.reaches(any()) } throws RuntimeException("go err")
        every { proxies.getProxy("wg2") } returns null
        stubWgAndRpnConfigs(listOf(1, 2), rpnActive = false)

        every { persistentState.pingv4Ips } returns V4_PROBE_IPS
        every { persistentState.pingv6Ips } returns V6_PROBE_IPS

        val adapter = newAdapter(tunnel)

        val net = adapter.proxyReaches()

        assertEquals(BraveVPNService.OverlayNetworks(false, false, true, 1380), net)
    }

    @Test
    fun `proxyReaches skips checks when tunnel is disconnected`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns false

        val adapter = newAdapter(tunnel)

        val net = adapter.proxyReaches()

        assertEquals(BraveVPNService.OverlayNetworks(), net)
    }

    @Test
    fun `createHop returns no tunnel when disconnected`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns false

        val adapter = newAdapter(tunnel)

        val out = adapter.createHop("wg1", "wg2")

        assertEquals(Pair(false, "no tunnel"), out)
    }


    @Test
    fun `companion getIpString handles null and empty`() {
        assertEquals("", GoVpnAdapter.getIpString(null, null))
        assertEquals("", GoVpnAdapter.getIpString(context, ""))
    }

    @Test
    fun `companion replaceHostWithIp replaces host with first ipv4`() {
        assertEquals(
            "https://8.8.8.8/dns-query",
            GoVpnAdapter.replaceHostWithIp("https://dns.google.com/dns-query", "8.8.8.8,3.4.2.3")
        )
    }

    @Test
    fun `companion replaceHostWithIp brackets ipv6`() {
        assertEquals(
            "https://[2606:4700:20::681a:e1e]/dns-query",
            GoVpnAdapter.replaceHostWithIp("https://dns.google.com/dns-query", "2606:4700:20::681a:e1e,8.8.8.8")
        )
    }

    @Test
    fun `companion replaceHostWithIp returns url unchanged when no ip`() {
        val url = "https://dns.google.com/dns-query"
        assertEquals(url, GoVpnAdapter.replaceHostWithIp(url, ""))
    }

    @Test
    fun `companion replaceHostWithIp keeps path and preserves http scheme`() {
        assertEquals(
            "http://172.67.70.254/",
            GoVpnAdapter.replaceHostWithIp("http://basic.rethinkdns.com/", "172.67.70.254,104.26.14.30")
        )
    }

    @Test
    fun `another network renews the servers whose connection stays open, and no others`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true
        val open = setOf(AppConfig.DnsType.DOH, AppConfig.DnsType.DOT, AppConfig.DnsType.ODOH, AppConfig.DnsType.SMART_DNS)
        AppConfig.DnsType.entries.forEach { type ->
            every { appConfig.getDnsType() } returns type
            val adapter = spyk(newAdapter(tunnel))
            coEvery { adapter.addTransport(any()) } returns Unit

            adapter.renewDnsConnections("nwChange")

            coVerify(exactly = if (type in open) 1 else 0) { adapter.addTransport("nwChange") }
        }
    }

    @Test
    fun `smoke disconnected guard for critical suspend methods`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns false
        val adapter = spyk(newAdapter(tunnel), recordPrivateCalls = true)

        adapter.initResolverProxiesPcap(tunnelOptions())
        adapter.addTransport()
        adapter.unlink()
        adapter.refreshResolvers()
        adapter.closeTun()
        adapter.setDialStrategy()
        adapter.setTransparency()
        adapter.undelegatedDomains()
        adapter.setExperimentalWireGuardSettings()
        adapter.setAutoDialsParallel()
        adapter.setAutoMode()
        adapter.addMultipleDnsAsPlus()
        adapter.getPlusResolvers()
        adapter.getPlusTransportById("x")
        adapter.proxyReaches()

        assertTrue(true)
    }

    @Test
    fun `resolveDohUrlAndIps prefers trimmed dohIp over catalog lookup`() {
        val adapter = newAdapter(mockk(relaxed = true))
        val doh = DoHEndpoint(
            id = 1,
            dohName = "Custom",
            dohURL = "https://dns.google/dns-query",
            dohIp = " 1.2.3.4 , , 5.6.7.8 ",
            dohExplanation = null,
            isSelected = true,
            isCustom = true,
            isSecure = true,
            modifiedDataTime = 0L,
            latency = 0,
        )

        val (url, ips) = adapter.resolveDohUrlAndIps(doh)

        assertEquals("https://dns.google/dns-query", url)
        assertEquals("1.2.3.4,5.6.7.8", ips)
    }

    @Test
    fun `resolveDohUrlAndIps falls back when dohIp blank and downgrades uppercase https when insecure`() {
        val adapter = newAdapter(mockk(relaxed = true))
        val doh = DoHEndpoint(
            id = 2,
            dohName = "Downgraded",
            dohURL = "HTTPS://dns.google/dns-query",
            dohIp = "   ",
            dohExplanation = null,
            isSelected = true,
            isCustom = true,
            isSecure = false,
            modifiedDataTime = 0L,
            latency = 0,
        )

        val (url, ips) = adapter.resolveDohUrlAndIps(doh)

        assertEquals("http://dns.google/dns-query", url)
        assertEquals(GoVpnAdapter.getIpString(context, "HTTPS://dns.google/dns-query"), ips)
    }

    @Test
    fun `resolveDotUrlAndIps normalizes uppercase tls scheme brackets ipv6 and respects isSecure`() {
        val adapter = newAdapter(mockk(relaxed = true))
        val bareIpv6Secure = DoTEndpoint(
            id = 1,
            name = "CF v6",
            url = "TLS://2606:4700:4700::1111",
            desc = null,
            isSelected = true,
            isCustom = true,
            isSecure = true,
            modifiedDataTime = 0L,
            latency = 0,
        )
        val insecure = DoTEndpoint(
            id = 2,
            name = "Insecure",
            url = "tls://dns.quad9.net",
            desc = null,
            isSelected = true,
            isCustom = true,
            isSecure = false,
            modifiedDataTime = 0L,
            latency = 0,
        )

        val (secureUrl, _) = adapter.resolveDotUrlAndIps(bareIpv6Secure)
        val (insecureUrl, _) = adapter.resolveDotUrlAndIps(insecure)

        assertEquals("tls://[2606:4700:4700::1111]", secureUrl)
        assertEquals("dns.quad9.net", insecureUrl)
    }

    @Test
    fun `resolveDohUrlAndIps trims dohIp list and preserves ipv6 brackets without double wrapping dot`() {
        val adapter = newAdapter(mockk(relaxed = true))
        val dohV6 = DoHEndpoint(
            id = 3,
            dohName = "CF v6",
            dohURL = "https://cloudflare-dns.com/dns-query",
            dohIp = " 2606:4700:4700::1111 , 2606:4700:4700::1001 ",
            dohExplanation = null,
            isSelected = true,
            isCustom = true,
            isSecure = true,
            modifiedDataTime = 0L,
            latency = 0,
        )
        val dotBracketedWithPort = DoTEndpoint(
            id = 3,
            name = "CF v6 Port",
            url = "TLS://[2606:4700:4700::1111]:853",
            desc = null,
            isSelected = true,
            isCustom = true,
            isSecure = true,
            modifiedDataTime = 0L,
            latency = 0,
        )

        val (dohUrl, dohIps) = adapter.resolveDohUrlAndIps(dohV6)
        val (dotUrl, _) = adapter.resolveDotUrlAndIps(dotBracketedWithPort)

        assertEquals("https://cloudflare-dns.com/dns-query", dohUrl)
        assertEquals("2606:4700:4700::1111,2606:4700:4700::1001", dohIps)
        assertEquals("tls://[2606:4700:4700::1111]:853", dotUrl)
    }

    @Test
    fun `onLowMemory throws when firestack native is unavailable`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        val adapter = newAdapter(tunnel)

        var threw = false
        try {
            adapter.onLowMemory()
        } catch (_: Throwable) {
            threw = true
        }

        assertTrue(threw)
    }

    @Test
    fun `addHttpEndpoint failure keeps proxy config in AppConfig and tracks for retry`() = runTest {
        GlobalProxyHandler.stop()
        val tunnel = mockk<Tunnel>(relaxed = true)
        val proxies = mockk<Proxies>(relaxed = true)
        every { tunnel.isConnected } returns true
        every { tunnel.proxies } returns proxies
        every { proxies.addProxy(ProxyManager.ID_HTTP_BASE, "http://127.0.0.1:8080") } throws RuntimeException("boom")
        every { appConfig.isCustomHttpProxyEnabled() } returns true
        val endpoint = ProxyEndpoint(
            id = 1,
            proxyName = "LocalHttp",
            proxyMode = 1,
            proxyType = "HTTP",
            proxyAppName = null,
            proxyIP = "http://127.0.0.1:8080",
            proxyPort = 8080,
            userName = null,
            password = null,
            isSelected = true,
            isCustom = true,
            isUDP = false,
            modifiedDataTime = 0L,
            latency = 0
        )
        coEvery { appConfig.getHttpProxyDetails() } returns endpoint

        val adapter = newAdapter(tunnel)
        adapter.readdHttpProxy()
        advanceUntilIdle()

        coVerify(exactly = 0) { appConfig.removeProxy(any(), any()) }
        assertTrue(GlobalProxyHandler.stats().contains("id: ${ProxyManager.ID_HTTP_BASE},"))
        GlobalProxyHandler.stop()
    }

    /** wg1 goes through wg2; both are on. */
    private fun hopSetUp(proxies: Proxies): GoVpnAdapter {
        val tunnel = mockk<Tunnel>(relaxed = true) {
            every { isConnected } returns true
            every { this@mockk.proxies } returns proxies
        }
        mockkObject(WireguardManager, WgHopManager, GlobalProxyHandler)
        every { GlobalProxyHandler.track(any()) } just Runs
        every { GlobalProxyHandler.trackIfAbsent(any()) } just Runs
        every { WireguardManager.getConfigFilesById(any()) } returns mockk(relaxed = true) { every { isActive } returns true }
        every { WireguardManager.getConfigById(any()) } returns mockk(relaxed = true)
        every { WireguardManager.getOneWireGuardProxyId() } returns null
        every { WireguardManager.enableHop(any()) } just Runs
        coEvery { WgHopManager.getHop(any<String>()) } answers { if (firstArg<String>() == "wg1") "wg2" else "" }
        every { WgHopManager.getMapByHop(any()) } answers {
            if (firstArg<String>() == "wg2") listOf(WgHopMap(1, "wg1", "wg2", true, "")) else emptyList()
        }
        return newAdapter(tunnel)
    }

    @Test
    fun `a vpn that goes through another gets that hop as soon as it is added`() = runTest {
        val proxies = mockk<Proxies>(relaxed = true)
        every { proxies.getProxy("wg1") } throws Exception("not there yet")
        hopSetUp(proxies).addWgProxy("wg1")
        verifyOrder {
            proxies.addProxy("wg1", any())
            proxies.hop("wg2", "wg1")
        }
    }

    @Test
    fun `only a vpn whose hop will come is told to wait for it`() = runTest {
        /** What the tunnel gets for [id]: whether it waits. [one]: wg1 is the only vpn. */
        suspend fun waits(id: String, wanted: Boolean = true, hopRuns: Boolean = true, one: Boolean = false): Boolean {
            val proxies = mockk<Proxies>(relaxed = true)
            every { proxies.getProxy(any()) } throws Exception("not there yet")
            val texts = mutableListOf<String>()
            every { proxies.addProxy(id, capture(texts)) } returns mockk(relaxed = true)
            val adapter = hopSetUp(proxies)
            every { persistentState.waitForHop } returns wanted
            every { WireguardManager.getConfigFilesById(2) } returns mockk(relaxed = true) { every { isActive } returns hopRuns }
            every { WireguardManager.getConfigById(any()) } returns mockk(relaxed = true) {
                coEvery { toWgUserspaceString(any(), any(), any()) } returns "private_key=00\n"
            }
            if (one) every { WireguardManager.getOneWireGuardProxyId() } returns 1
            adapter.addWgProxy(id)
            assertTrue(texts.single().endsWith("private_key=00\n"))
            return texts.single().startsWith("hop=required\n")
        }
        assertTrue(waits("wg1"))
        assertTrue("its hop is started with it", waits("wg1", hopRuns = false))
        assertFalse("switched off", waits("wg1", wanted = false))
        assertFalse("goes through no other", waits("wg2"))
        assertTrue(waits("wg1", one = true))
        assertFalse("a single vpn does not start its hop", waits("wg1", hopRuns = false, one = true))
    }

    @Test
    fun `a hop that starts later takes the vpns that wait for it, once`() = runTest {
        val proxies = mockk<Proxies>(relaxed = true)
        val origin = mockk<Proxy>(relaxed = true)
        every { proxies.getProxy("wg2") } returns null
        every { proxies.getProxy("wg1") } returns origin
        every { origin.router().via() } throws Exception("no hop")
        val adapter = hopSetUp(proxies)
        adapter.handleOnWgAdded("wg2")
        verify(exactly = 1) { proxies.hop("wg2", "wg1") }

        every { origin.router().via().id() } returns "wg2"
        adapter.handleOnWgAdded("wg2")
        verify(exactly = 1) { proxies.hop(any(), any()) }
    }

    @Test
    fun `pauseAndResumeProxies pauses empty-ssid wg proxies when offline or ethernet and resumes on wifi`() =
        runTest {
            mockkObject(WireguardManager)
            every { persistentState.wgTaskerAutomationEnabled } returns false

            val tunnel = mockk<Tunnel>(relaxed = true)
            val proxies = mockk<Proxies>(relaxed = true)
            val wgProxy = mockk<Proxy>(relaxed = true)
            every { tunnel.isConnected } returns true
            every { tunnel.proxies } returns proxies
            every { proxies.getProxy("wg1") } returns wgProxy

            val wgCfg = mockk<com.celzero.bravedns.wireguard.Config>()
            every { wgCfg.getId() } returns 1
            val wgFiles = WgConfigFilesImmutable(
                id = 1,
                name = "wg-ssid",
                configPath = "/test/wg1.conf",
                serverResponse = "",
                isActive = true,
                isCatchAll = false,
                isLockdown = false,
                oneWireGuard = false,
                useOnlyOnMetered = false,
                isDeletable = true,
                ssidEnabled = true,
                ssids = "",
                isSplitProxy = false
            )
            every { WireguardManager.getConfigFilesById(1) } returns wgFiles


            // Offline / Ethernet: isMobileActive = false, isWifiActive = false -> pause both
            every { wgProxy.status() } returns Backend.TOK
            every { wgProxy.pause() } returns true

            val adapter = newAdapter(tunnel)
            adapter.pauseAndResumeProxies(
                wgConfigs = listOf(wgCfg),
                isMobileActive = false,
                isWifiActive = false,
                ssid = ""
            )

            verify(exactly = 1) { wgProxy.pause() }

            // Connected to Wi-Fi (SSID blank without location permission): resume both
            every { wgProxy.status() } returns Backend.TPU
            every { wgProxy.resume() } returns true

            adapter.pauseAndResumeProxies(
                wgConfigs = listOf(wgCfg),
                isMobileActive = false,
                isWifiActive = true,
                ssid = ""
            )

            verify(exactly = 1) { wgProxy.resume() }
        }

    @Test
    fun `pauseAndResumeProxies handles split-family wifi and mobile simultaneously`() = runTest {
        mockkObject(WireguardManager)
        every { persistentState.wgTaskerAutomationEnabled } returns false

        val tunnel = mockk<Tunnel>(relaxed = true)
        val proxies = mockk<Proxies>(relaxed = true)
        every { tunnel.isConnected } returns true
        every { tunnel.proxies } returns proxies

        val mobileProxy = mockk<Proxy>(relaxed = true)
        val homeWifiProxy = mockk<Proxy>(relaxed = true)
        val officeWifiProxy = mockk<Proxy>(relaxed = true)
        every { proxies.getProxy("wg1") } returns mobileProxy
        every { proxies.getProxy("wg2") } returns homeWifiProxy
        every { proxies.getProxy("wg3") } returns officeWifiProxy

        every { mobileProxy.status() } returns Backend.TPU
        every { mobileProxy.resume() } returns true
        every { homeWifiProxy.status() } returns Backend.TPU
        every { homeWifiProxy.resume() } returns true
        every { officeWifiProxy.status() } returns Backend.TOK
        every { officeWifiProxy.pause() } returns true

        val cfg1 = mockk<com.celzero.bravedns.wireguard.Config>().apply { every { getId() } returns 1 }
        val cfg2 = mockk<com.celzero.bravedns.wireguard.Config>().apply { every { getId() } returns 2 }
        val cfg3 = mockk<com.celzero.bravedns.wireguard.Config>().apply { every { getId() } returns 3 }

        every { WireguardManager.getConfigFilesById(1) } returns WgConfigFilesImmutable(
            1, "mob", "/1.conf", "", isActive = true, isCatchAll = false, isLockdown = false,
            oneWireGuard = false, useOnlyOnMetered = true, isDeletable = true, ssidEnabled = false,
            ssids = "", isSplitProxy = false
        )
        every { WireguardManager.getConfigFilesById(2) } returns WgConfigFilesImmutable(
            2, "home", "/2.conf", "", isActive = true, isCatchAll = false, isLockdown = false,
            oneWireGuard = false, useOnlyOnMetered = false, isDeletable = true, ssidEnabled = true,
            ssids = """[{"name":"HomeWiFi","type":"equal_exact"}]""", isSplitProxy = false
        )
        every { WireguardManager.getConfigFilesById(3) } returns WgConfigFilesImmutable(
            3, "office", "/3.conf", "", isActive = true, isCatchAll = false, isLockdown = false,
            oneWireGuard = false, useOnlyOnMetered = false, isDeletable = true, ssidEnabled = true,
            ssids = """[{"name":"OfficeWiFi","type":"equal_exact"}]""", isSplitProxy = false
        )

        val adapter = newAdapter(tunnel)
        adapter.pauseAndResumeProxies(
            wgConfigs = listOf(cfg1, cfg2, cfg3),
            isMobileActive = true,
            isWifiActive = true,
            ssid = "HomeWiFi"
        )

        verify(exactly = 1) { mobileProxy.resume() }
        verify(exactly = 1) { homeWifiProxy.resume() }
        verify(exactly = 1) { officeWifiProxy.pause() }
    }

    @Test
    fun `pauseAndResumeProxies skips redundant pause when restricted proxy is already TPU`() = runTest {
        mockkObject(WireguardManager)
        every { persistentState.wgTaskerAutomationEnabled } returns false

        val tunnel = mockk<Tunnel>(relaxed = true)
        val proxies = mockk<Proxies>(relaxed = true)
        val wgProxy = mockk<Proxy>(relaxed = true)
        every { tunnel.isConnected } returns true
        every { tunnel.proxies } returns proxies
        every { proxies.getProxy("wg1") } returns wgProxy
        every { wgProxy.status() } returns Backend.TPU

        val cfg = mockk<com.celzero.bravedns.wireguard.Config>().apply { every { getId() } returns 1 }
        every { WireguardManager.getConfigFilesById(1) } returns WgConfigFilesImmutable(
            1, "mob", "/1.conf", "", isActive = true, isCatchAll = false, isLockdown = false,
            oneWireGuard = false, useOnlyOnMetered = true, isDeletable = true, ssidEnabled = false,
            ssids = "", isSplitProxy = false
        )

        val adapter = newAdapter(tunnel)
        adapter.pauseAndResumeProxies(
            wgConfigs = listOf(cfg),
            isMobileActive = false,
            isWifiActive = true,
            ssid = "HomeWiFi"
        )

        verify(exactly = 0) { wgProxy.pause() }
        verify(exactly = 0) { wgProxy.resume() }
    }

    @Test
    fun `pauseAndResumeProxies keeps not-equal only SSID rules active on mobile and ethernet while pausing on excluded or unknown wifi`() =
        runTest {
            mockkObject(WireguardManager)
            every { persistentState.wgTaskerAutomationEnabled } returns false

            val tunnel = mockk<Tunnel>(relaxed = true)
            val proxies = mockk<Proxies>(relaxed = true)
            val wgProxy = mockk<Proxy>(relaxed = true)
            every { tunnel.isConnected } returns true
            every { tunnel.proxies } returns proxies
            every { proxies.getProxy("wg1") } returns wgProxy

            val exclJson = """[{"name":"HomeWiFi","type":"notequal_exact"}]"""
            val wgCfg = mockk<com.celzero.bravedns.wireguard.Config>().apply { every { getId() } returns 1 }
            every { WireguardManager.getConfigFilesById(1) } returns WgConfigFilesImmutable(
                1, "excl", "/1.conf", "", isActive = true, isCatchAll = false, isLockdown = false,
                oneWireGuard = false, useOnlyOnMetered = false, isDeletable = true, ssidEnabled = true,
                ssids = exclJson, isSplitProxy = false
            )

            // Mobile data -> resumes both under Option A
            every { wgProxy.status() } returns Backend.TPU
            every { wgProxy.resume() } returns true

            val adapter = newAdapter(tunnel)
            adapter.pauseAndResumeProxies(
                wgConfigs = listOf(wgCfg),
                isMobileActive = true,
                isWifiActive = false,
                ssid = "",
                hasActiveNetwork = true
            )
            verify(exactly = 1) { wgProxy.resume() }

            // Ethernet -> stays resumed / resumes
            adapter.pauseAndResumeProxies(
                wgConfigs = listOf(wgCfg),
                isMobileActive = false,
                isWifiActive = false,
                ssid = "",
                hasActiveNetwork = true
            )
            verify(exactly = 2) { wgProxy.resume() }

            // Excluded Wi-Fi HomeWiFi -> pauses both
            every { wgProxy.status() } returns Backend.TOK
            every { wgProxy.pause() } returns true

            adapter.pauseAndResumeProxies(
                wgConfigs = listOf(wgCfg),
                isMobileActive = false,
                isWifiActive = true,
                ssid = "HomeWiFi",
                hasActiveNetwork = true
            )
            verify(exactly = 1) { wgProxy.pause() }

            // Wi-Fi with unknown SSID is not the excluded one, so it is not paused again
            adapter.pauseAndResumeProxies(
                wgConfigs = listOf(wgCfg),
                isMobileActive = false,
                isWifiActive = true,
                ssid = "",
                hasActiveNetwork = true
            )
            verify(exactly = 1) { wgProxy.pause() }
        }


    @Test
    fun `tunnel lifecycle methods log structured EventType and cause details`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true
        val resolver = mockk<DNSResolver>(relaxed = true)
        every { tunnel.resolver } returns resolver
        val transport = mockk<DNSTransport>(relaxed = true)
        every { resolver.get(Backend.Preferred) } returns transport
        every { transport.id() } returns Backend.Preferred
        every { transport.status() } returns 0
        every { appConfig.getBraveMode() } returns AppConfig.BraveMode.DNS_FIREWALL
        every { persistentState.enableDnsAlg } returns true
        every { persistentState.splitDns } returns false

        val adapter = spyk(newAdapter(tunnel), recordPrivateCalls = true)
        coEvery { adapter.initResolverProxiesPcap(any(), any(), any()) } just Runs
        every { adapter.setTunMode(any(), any(), any()) } just Runs

        assertTrue(adapter.updateLinkAndRoutes(11L, 1500, 1400, 3L, cause = "nwConnect"))
        assertTrue(adapter.restartTunnel(12L, 1500, 1400, 3L, cause = "lockdown"))
        adapter.unlink(cause = "restartVpn:lockdown")
        assertTrue(adapter.updateTun(tunnelOptions(), cause = "onStartCommand"))
        adapter.refreshResolvers(cause = "uiRefresh")
        adapter.setDnsAlg(cause = "pref:DNS_ALG")
        adapter.closeTun(cause = "stopVpn:home")

        coVerify(exactly = 1) {
            adapter.initResolverProxiesPcap(any(), "updateTun:onStartCommand", false)
        }
        verify(exactly = 1) {
            adapter.setTunMode(any(), "updateTun:onStartCommand", false)
        }
        verify(exactly = 0) {
            eventLogger.log(
                any(),
                any(),
                "update link (nwConnect)",
                any(),
                any(),
                any()
            )
            eventLogger.log(
                any(),
                any(),
                "restart tunnel (lockdown)",
                any(),
                any(),
                any()
            )
            eventLogger.log(
                any(),
                any(),
                "update tun (onStartCommand)",
                any(),
                any(),
                any()
            )
        }
        verify {
            eventLogger.log(
                EventType.TUN_UPDATE,
                Severity.MEDIUM,
                "tunnel unlinked (restartVpn:lockdown)",
                EventSource.VPN,
                false,
                "cause=restartVpn:lockdown"
            )
            eventLogger.log(
                EventType.DNS_SERVER_CHANGE,
                Severity.LOW,
                "refresh resolvers (uiRefresh)",
                EventSource.VPN,
                false,
                match { it.contains("cause=uiRefresh") && it.contains("mainDnsOK=true") }
            )
            eventLogger.log(
                EventType.DNS_SERVER_CHANGE,
                Severity.LOW,
                "set dns alg (pref:DNS_ALG)",
                EventSource.VPN,
                false,
                match { it.contains("cause=pref:DNS_ALG") && it.contains("enableDnsAlg=true") }
            )
            eventLogger.log(
                EventType.TUN_CLOSED,
                Severity.MEDIUM,
                "tunnel disconnected (stopVpn:home)",
                EventSource.VPN,
                false,
                "cause=stopVpn:home"
            )
        }
    }

    @Test
    fun `tunnel failure paths record lastTunnelError and log TUN_ERROR or DNS_FAIL`() = runTest {
        val tunnel = mockk<Tunnel>(relaxed = true)
        every { tunnel.isConnected } returns true
        every { tunnel.setLinkAndRoutes2(any(), any(), any(), any()) } throws IllegalStateException("bad link")
        every { tunnel.restart(any(), any(), any(), any()) } throws IllegalStateException("bad restart")
        every { tunnel.unlink() } throws IllegalStateException("bad unlink")

        val adapter = newAdapter(tunnel)
        assertFalse(adapter.updateLinkAndRoutes(11L, 1500, 1400, 3L, cause = "nwChg"))
        assertTrue(adapter.lastTunnelError?.contains("IllegalStateException: bad link") == true)

        assertFalse(adapter.restartTunnel(12L, 1500, 1400, 3L, cause = "lockdown"))
        assertTrue(adapter.lastTunnelError?.contains("IllegalStateException: bad restart") == true)

        adapter.unlink(cause = "preEstablish")

        every { tunnel.isConnected } returns false
        assertFalse(adapter.setSystemDns(listOf("1.1.1.1"), cause = "sysDns:nwConnect"))

        verify {
            eventLogger.log(
                EventType.TUN_ERROR,
                Severity.HIGH,
                "update link failed (nwChg)",
                EventSource.VPN,
                false,
                match { it.contains("cause=nwChg") && it.contains("bad link") }
            )
            eventLogger.log(
                EventType.TUN_ERROR,
                Severity.HIGH,
                "restart tunnel failed (lockdown)",
                EventSource.VPN,
                false,
                match { it.contains("cause=lockdown") && it.contains("bad restart") }
            )
            eventLogger.log(
                EventType.TUN_ERROR,
                Severity.HIGH,
                "tunnel unlink error (preEstablish)",
                EventSource.VPN,
                false,
                match { it.contains("cause=preEstablish") && it.contains("bad unlink") }
            )
            eventLogger.log(
                EventType.DNS_FAIL,
                Severity.CRITICAL,
                "set system dns failed (sysDns:nwConnect)",
                EventSource.VPN,
                false,
                match { it.contains("cause=sysDns:nwConnect") && it.contains("Tunnel is not connected") }
            )
        }
    }

}
