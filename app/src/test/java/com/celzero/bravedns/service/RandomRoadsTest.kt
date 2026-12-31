/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import org.junit.Assert.assertEquals
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import com.celzero.bravedns.R
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.data.ConnTrackerMetaData
import com.celzero.bravedns.database.AppInfo
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.database.WgConfigFilesRepository
import com.celzero.bravedns.database.WgHopMapRepository
import com.celzero.bravedns.net.manager.ConnectionTracer
import com.celzero.bravedns.shadows.LenientResourcesShadow
import com.celzero.bravedns.shadows.ShadowBackend
import com.celzero.bravedns.shadows.ShadowGoSeq
import com.celzero.bravedns.shadows.ShadowMark
import com.celzero.bravedns.ui.compose.lines.Lane
import com.celzero.bravedns.util.Constants.Companion.INVALID_UID
import com.celzero.bravedns.util.Constants.Companion.RETHINK_PACKAGE
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.bravedns.wireguard.Config
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.intra.Mark
import io.mockk.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.random.Random

/**
 * Where connections go, tried with thousands of made-up set-ups instead of a few chosen ones. The
 * real code decides; [expected] is a second, much simpler description of what the user was
 * promised, and both have to agree. A set-up that fails is made as small as it gets first.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(
    sdk = [28],
    shadows = [ShadowBackend::class, ShadowGoSeq::class, ShadowMark::class, LenientResourcesShadow::class]
)
class RandomRoadsTest {
    private data class Vpn(
        val id: Int,
        val on: Boolean = false,
        val forRest: Boolean = false,
        val orWait: Boolean = false,
        val alone: Boolean = false,
        val split: Boolean = false,
        // whether it is up: the tunnel passes over one that is not
        val up: Boolean = true
    )

    private data class Setup(
        val vpns: List<Vpn>,
        val appVpns: Set<Int> = emptySet(),
        val outside: Boolean = false,
        val vpnOnly: Boolean = false,
        val lockAll: Boolean = false,
        val siteApp: String = "",
        val ipApp: String = "",
        val siteAll: String = "",
        val ipAll: String = ""
    )

    private lateinit var now: Setup
    private lateinit var state: PersistentState
    // the constant check asks for the settings anew each time
    private lateinit var ownState: PersistentState
    private lateinit var mark: Mark
    private var puts = 0

    private fun field(name: String) = WireguardManager::class.java.getDeclaredField(name).apply { isAccessible = true }

    /** The stand-in an object holds, which may be from an earlier test: it asks only once. */
    @Suppress("UNCHECKED_CAST")
    private fun <T> heldBy(owner: Any, name: String): T =
        (owner.javaClass.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(owner) as Lazy<T>).value

    @Suppress("UNCHECKED_CAST")
    private fun put(s: Setup) {
        now = s
        field("mappings").set(WireguardManager, s.vpns.map {
            WgConfigFilesImmutable(it.id, "vpn${it.id}", "/none", "", it.on, it.forRest, it.orWait, it.alone, false, true, false, "", it.split)
        })
        val configs = field("configs").get(WireguardManager) as CopyOnWriteArraySet<Config>
        if (configs.map { it.getId() }.toSet() != s.vpns.map { it.id }.toSet()) {
            configs.clear()
            s.vpns.forEach { v -> configs.add(mockk(relaxed = true) { every { getId() } returns v.id; every { getName() } returns "vpn${v.id}" }) }
        }
        // the stand-ins remember every question, and get slower with each
        if (++puts % 100 == 0) {
            clearMocks(state, ownState, mark, answers = false)
            clearMocks(FirewallManager, ProxyManager, DomainRulesManager, IpRulesManager, AppKillSwitch, answers = false)
        }
    }

    private val ctx by lazy {
        TunFlowManager.FlowContext(
            connectivityManager = mockk<ConnectivityManager>(relaxed = true), underlyingNetworks = null, keyguardManager = null,
            vpnAdapter = null, connTracer = mockk<ConnectionTracer>(relaxed = true), prevDns = emptySet(), isPrimaryUser = true,
            context = mockk<Context>(relaxed = true), notificationManager = mockk<NotificationManager>(relaxed = true),
            scope = CoroutineScope(SupervisorJob()), isLockdownEnabled = { false }, isAppPaused = { false },
            usageAccessGranted = { true }, onUsageAccessLost = {}, onVpnLockdownStateChanged = {}, handleWgProxyToPing = {},
            isIfaceCellular = { false }, isIfaceMetered = { false }, isActiveIfaceCellular = { false }, isActiveIfaceMetered = { false },
            observedNetworks = emptyList(), recentlyLostHandles = emptySet()
        )
    }

    /** What the tunnel does with the answer: the first of the list that is up takes the connection. */
    private suspend fun road(up: Set<Int>, uid: Int = APP, protocol: Int = 6): String {
        val cm = ConnTrackerMetaData(uid, 0, "10.111.222.1", 54321, IP, 443, 0L, false, "", "", "", protocol, SITE, "c", "")
        val said = TunFlowManager.determineProxyDetails(ctx, cm, rinr = false, forUpstreamAnswer = true).pidcsv.orEmpty()
        said.split(",").map { it.trim() }.forEach {
            when {
                // the engine takes an empty answer for "outside"
                it.isEmpty() || it == Backend.Exit || it == Backend.Base || it == Backend.Auto -> return OUTSIDE
                it == Backend.Block || it == Backend.BlockAll -> return WAITS
                it.removePrefix("wg").toInt() in up -> return it
            }
        }
        return WAITS
    }

    /** What the layer view tells the user, from the same answer. */
    private suspend fun shown(): String {
        val cm = ConnTrackerMetaData(APP, 0, "10.111.222.1", 54321, IP, 443, 0L, false, "", "", "", 6, SITE, "c", "")
        val said = TunFlowManager.determineProxyDetails(ctx, cm, rinr = false, forUpstreamAnswer = true).pidcsv.orEmpty()
        val map = RoadMap(true, now.vpns.map { Road("wg${it.id}", "vpn${it.id}", if (!it.on) Road.State.OFF else if (it.up) Road.State.RUNS else Road.State.DOWN) })
        val road = Layers.Way(RoadApp(APP, "", ""), roads = Layers.roadsOf(said.split(",").filter { it.isNotEmpty() }, map)).road()
        return when (road?.id) { null -> WAITS; Roads.OUTSIDE -> OUTSIDE; else -> road.id }
    }

    private suspend fun road(uid: Int = APP, protocol: Int = 6) = road(now.vpns.filter { it.on && it.up }.map { it.id }.toSet(), uid, protocol)

    /** Nobody knows whose ping it is: it goes with the rest, but not outside while an app has to wait for its VPN. */
    private fun expectedPing(s: Setup): String =
        expected(s.copy(appVpns = emptySet(), outside = false, siteApp = "", ipApp = "", vpnOnly = s.vpnOnly || s.vpns.any { it.orWait && it.id in s.appVpns }))

    /** The promise, in the words of the app: rules for a website, for the app, then for the rest. */
    private fun expected(s: Setup): String {
        val on = s.vpns.filter { it.on }
        fun first(of: List<Vpn>) = of.firstOrNull { it.up }?.let { "wg${it.id}" }
        val own = s.siteApp.ifEmpty { s.ipApp }
        val rule = own.ifEmpty { s.siteAll.ifEmpty { s.ipAll } }
        // a rule for everybody opens no hole in "only through a VPN" of one app
        val mayLeave = !s.lockAll && !(s.vpnOnly && own.isEmpty())
        val named = rule.removePrefix("!").split("+").filter { it.startsWith("wg") }.map { it.drop(2).toInt() }

        if (rule.startsWith("wg")) {
            val road = named.mapNotNull { id -> on.find { it.id == id } }
            return first(road) ?: if (road.isEmpty() && rule.endsWith("+direct") && mayLeave) OUTSIDE else WAITS
        }
        if (rule == "direct" && mayLeave) return OUTSIDE
        if (rule == "direct" && s.lockAll) return WAITS
        val never = if (rule.startsWith("!")) named.toSet() else emptySet()
        // "direct" for everybody does not count for this app, but still outranks its "outside"
        if (s.outside && rule != "direct") return if (s.lockAll || s.vpnOnly) WAITS else OUTSIDE

        val alone = on.find { it.alone }
        if (alone != null) {
            if (alone.id in never) return if (s.lockAll || s.vpnOnly) WAITS else OUTSIDE
            return first(listOf(alone)) ?: if (alone.split && !alone.orWait && !s.lockAll && !s.vpnOnly) OUTSIDE else WAITS
        }
        val mine = s.appVpns.filter { it !in never }.mapNotNull { id -> s.vpns.find { it.id == id } }
        val rest = on.filter { it.forRest && it.id !in never }
        val waits = mine.any { it.orWait }
        first(mine.filter { it.on })?.let { return it }
        if (waits) return WAITS
        if (s.vpnOnly && s.appVpns.isNotEmpty()) return WAITS
        first(rest)?.let { return it }
        return if (s.lockAll || s.vpnOnly || rest.any { it.orWait }) WAITS else OUTSIDE
    }

    private fun Random.often(percent: Int) = nextInt(100) < percent

    private fun Random.rule(): String {
        val ids = (1..VPNS).shuffled(this).take(1 + nextInt(2)).joinToString("+") { "wg$it" }
        return when (nextInt(4)) {
            0 -> "direct"
            1 -> "!$ids"
            2 -> "$ids+direct"
            else -> ids
        }
    }

    private fun Random.setup(): Setup {
        val alone = if (often(20)) 1 + nextInt(VPNS) else 0
        return Setup(
            vpns = (1..VPNS).map { Vpn(it, on = often(60) || it == alone, forRest = often(40), orWait = often(40), alone = it == alone, split = nextBoolean(), up = often(70)) },
            appVpns = (1..VPNS).filter { often(35) }.toSet(),
            outside = often(15), vpnOnly = often(25), lockAll = often(15),
            siteApp = if (often(20)) rule() else "", ipApp = if (often(15)) rule() else "",
            siteAll = if (often(20)) rule() else "", ipAll = if (often(15)) rule() else ""
        )
    }

    /** Set-ups with one thing less, to find the smallest one that still fails. */
    private fun Setup.simpler(): List<Setup> = buildList {
        if (siteApp != "") add(copy(siteApp = ""))
        if (ipApp != "") add(copy(ipApp = ""))
        if (siteAll != "") add(copy(siteAll = ""))
        if (ipAll != "") add(copy(ipAll = ""))
        if (outside) add(copy(outside = false))
        if (vpnOnly) add(copy(vpnOnly = false))
        if (lockAll) add(copy(lockAll = false))
        appVpns.forEach { add(copy(appVpns = appVpns - it)) }
        vpns.forEach { v ->
            listOf(v.copy(on = false, alone = false), v.copy(forRest = false), v.copy(orWait = false), v.copy(alone = false), v.copy(split = false), v.copy(up = true))
                .filter { it != v }.forEach { less -> add(copy(vpns = vpns.map { if (it.id == v.id) less else it })) }
        }
    }

    private suspend fun wrong(s: Setup): Boolean {
        put(s)
        return road() != expected(s)
    }

    @Before
    fun setUp() {
        startKoin {
            modules(module {
                single { mockk<PersistentState>(relaxed = true) }
                single { mockk<WgConfigFilesRepository>(relaxed = true) }
                single { mockk<WgHopMapRepository>(relaxed = true) }
                single { mockk<AppConfig>(relaxed = true) }
                single { mockk<NetLogTracker>(relaxed = true) }
                single { mockk<LogActivityAggregator>(relaxed = true) }
                single<Context> { mockk(relaxed = true) }
            })
        }
        runBlocking { WireguardManager.load(forceRefresh = true) }
        state = heldBy(TunFlowManager, "persistentState")
        ownState = org.koin.core.context.GlobalContext.get().get()
        every { state.autoProxyEnabled } returns false
        val config: AppConfig = heldBy(TunFlowManager, "appConfig")
        every { config.isCustomSocks5Enabled() } returns false
        every { config.isCustomHttpProxyEnabled() } returns false
        every { config.isOrbotProxyEnabled() } returns false
        every { config.isDnsProxyActive() } returns false
        val vpnState: PersistentState = heldBy(WireguardManager, "persistentState")
        every { vpnState.wgTaskerAutomationEnabled } returns false

        // the same one each time: making one takes longer than everything else here
        var said = ""
        mark = mockk<Mark>(relaxed = true) {
            every { pidcsv } answers { said }
            every { pidcsv = any() } answers { said = firstArg<String?>().orEmpty() }
        }
        TunFlowManager.setMarkFactoryForTest { said = ""; mark }
        every { state.wgGlobalLockdown } answers { now.lockAll }
        every { ownState.wgGlobalLockdown } answers { now.lockAll }
        mockkObject(FirewallManager, ProxyManager, DomainRulesManager, IpRulesManager, AppKillSwitch, VpnController, WireguardConfigFileManager)
        coEvery { FirewallManager.isAppExcludedFromProxy(any()) } answers { now.outside && firstArg<Int>() == APP }
        coEvery { FirewallManager.getPackageNameByUid(any()) } returns "com.example.app"
        every { ProxyManager.getProxyIdsForApp(any()) } answers { if (firstArg<Int>() == APP) now.appVpns.map { "wg$it" }.toSet() else emptySet() }
        every { ProxyManager.isAnyAppSelected(any()) } answers { firstArg<String>().removePrefix("wg").toInt() in now.appVpns }
        every { ProxyManager.getUidsForProxy(any()) } returns setOf(APP)
        coEvery { AppKillSwitch.isOn(any()) } answers { now.vpnOnly && firstArg<Int>() == APP }
        every { AppKillSwitch.isUsed() } answers { now.vpnOnly }
        every { DomainRulesManager.getRoute(any(), any()) } answers { when (firstArg<Int>()) { UID_EVERYBODY -> now.siteAll; APP -> now.siteApp; else -> "" } }
        every { IpRulesManager.getRoute(any(), any(), any()) } answers { when (firstArg<Int>()) { UID_EVERYBODY -> now.ipAll; APP -> now.ipApp; else -> "" } }
        every { VpnController.closeConnectionsIfNeeded(any(), any()) } just Runs
        coEvery { VpnController.notifyConnectionMonitor(any()) } just Runs
    }

    @After
    fun tearDown() {
        TunFlowManager.setMarkFactoryForTest(::Mark)
        field("mappings").set(WireguardManager, emptyList<WgConfigFilesImmutable>())
        (field("configs").get(WireguardManager) as CopyOnWriteArraySet<*>).clear()
        unmockkAll()
        stopKoin()
    }

    @Test
    fun `a ping of nobody knows whom leaves no hole`() = runBlocking {
        val seen = mutableMapOf<String, Int>()
        for (seed in 1..SETUPS) {
            val s = Random(seed).setup()
            put(s)
            for (protocol in listOf(1, 58)) {
                val went = road(INVALID_UID, protocol)
                assertEquals("seed $seed: $s", expectedPing(s), went)
                seen.merge(went, 1, Int::plus)
            }
        }
        assertTrue("$seen", seen.keys.containsAll(listOf(OUTSIDE, WAITS, "wg1")))
    }

    @Test
    fun `every set-up sends a connection where the user was told it goes`() = runBlocking {
        val seen = mutableMapOf<String, Int>()
        for (seed in 1..SETUPS) {
            var s = Random(seed).setup()
            if (!wrong(s)) {
                assertEquals("set-up $seed is shown wrongly:\n$s", road(), shown())
                seen.merge(road().take(2), 1, Int::plus)
                continue
            }
            while (true) s = s.simpler().firstOrNull { wrong(it) } ?: break
            put(s)
            fail("set-up $seed goes ${road()}, not ${expected(s)}:\n$s")
        }
        // a test that only ever sees one outcome would prove little
        assertTrue(seen.toString(), listOf(OUTSIDE, WAITS, "wg").all { (seen[it.take(2)] ?: 0) > SETUPS / 20 })
    }

    private fun map() = RoadMap(true, now.vpns.map { Road("wg${it.id}", "vpn${it.id}", if (!it.on) Road.State.OFF else if (it.up) Road.State.RUNS else Road.State.DOWN) })

    /** The widget of an app must name the way its connections really take, whatever was chosen for it. */
    @Test
    fun `the widget of an app says where it really goes`() = runBlocking {
        coEvery { FirewallManager.connectionStatus(any()) } returns FirewallManager.ConnectionStatus.ALLOW
        coEvery { FirewallManager.appStatus(any()) } returns FirewallManager.FirewallStatus.NONE
        val seen = mutableMapOf<String, Int>()
        for (seed in 1..SETUPS) {
            val s = Random(seed).setup().copy(siteApp = "", ipApp = "", siteAll = "", ipAll = "")
            put(s)
            val way = AppWidget.wayOf(map(), false, APP)
            val said = when (way.note) {
                null -> way.lane
                R.string.lane_direct, R.string.lane_down_out -> OUTSIDE
                R.string.lane_down_waits -> WAITS
                else -> "?"
            }
            assertEquals("seed $seed\n$s", road(), said)
            // a VPN that failed is in red, one that was never meant to run is not
            if (way.note == R.string.lane_down_out) assertTrue("$s", s.vpns.any { it.on && !it.up })
            assertEquals(way.note == R.string.lane_down_waits || way.note == R.string.lane_down_out, way.lane == Lane.NONE)
            seen.merge(said.take(2) + way.note, 1, Int::plus)
        }
        assertTrue("$seen", seen.size == 4 && seen.values.all { it > 20 })
    }

    @Test
    fun `the widget of an app knows off, paused and blocked`() = runBlocking {
        coEvery { FirewallManager.connectionStatus(any()) } returns FirewallManager.ConnectionStatus.BOTH
        put(Setup(listOf(Vpn(1, on = true)), appVpns = setOf(1)))
        assertEquals(R.string.lane_offline, AppWidget.wayOf(map(), false, APP).note)
        // it stays blocked during a pause, see BraveVPNService.newBuilder
        assertEquals(R.string.lane_offline, AppWidget.wayOf(map(), true, APP).note)
        assertEquals(AppWidget.Companion.Way(Roads.OUTSIDE, R.string.hero_off), AppWidget.wayOf(map().copy(running = false), false, APP))
        coEvery { FirewallManager.connectionStatus(any()) } returns FirewallManager.ConnectionStatus.ALLOW
        assertEquals(AppWidget.Companion.Way(Roads.OUTSIDE, R.string.hero_paused), AppWidget.wayOf(map(), true, APP))
        coEvery { FirewallManager.appStatus(any()) } returns FirewallManager.FirewallStatus.EXCLUDE
        assertEquals(AppWidget.Companion.Way(Roads.OUTSIDE, R.string.lane_direct), AppWidget.wayOf(map(), false, APP))
    }

    /** It is marked as outside when it is installed, and stood on the home screen as if the user had chosen that. */
    @Test
    fun `Lanefork is not among the apps that go outside`() = runBlocking {
        fun app(uid: Int, name: String, outside: Boolean) = AppInfo(name, name, uid, false, 0, "", 0, 0, 0, outside, false, false)
        val apps = listOf(app(APP, "Chat", false), app(OTHER, "Bank", true), app(OTHER + 1, RETHINK_PACKAGE, true))
        coEvery { FirewallManager.getAppInfoSnapshot() } returns apps.associateBy { it.uid to it.packageName }
        every { FirewallManager.isUnknownPackage(any()) } returns false
        coEvery { DomainRulesManager.getDomainsByUid(any()) } returns emptyList()
        put(Setup(listOf(Vpn(1, on = true, forRest = true))))
        assertEquals(listOf("Bank", "Chat"), Roads.apps().map { it.name })
        assertEquals(listOf("Bank"), Roads.read().outside?.apps?.map { it.name })
    }

    /** The constant check must neither raise a false alarm nor miss a connection that got out. */
    @Test
    fun `the constant check allows what is right and nothing else`() = runBlocking {
        var held = 0
        for (seed in 1..SETUPS) {
            val s = Random(seed).setup()
            put(s)
            for ((uid, protocol) in listOf(APP to 6, INVALID_UID to 1, OTHER to 17)) {
                val allowed = RouteWatch.allowed(RouteWatch.Connection(uid, protocol, listOf(SITE), IP, 443))
                val went = road(uid, protocol)
                if (went != WAITS) assertTrue("seed $seed, false alarm for $uid: $went, not $allowed\n$s", (if (went == OUTSIDE) Roads.OUTSIDE else went) in allowed)
                // with every VPN down, only what may go outside does
                assertEquals("seed $seed, $uid\n$s", road(emptySet(), uid, protocol) == OUTSIDE, Roads.OUTSIDE in allowed)
                // a VPN that this connection has nothing to do with
                if (uid == APP && s.siteApp.isEmpty() && s.ipApp.isEmpty() && s.siteAll.isEmpty() && s.ipAll.isEmpty()) {
                    s.vpns.filter { !it.forRest && !it.alone && it.id !in s.appVpns }.forEach { assertTrue("seed $seed ${it.id}\n$s", "wg${it.id}" !in allowed) }
                }
                if (Roads.OUTSIDE !in allowed) held++
            }
        }
        assertTrue("$held", held > SETUPS / 2)
    }

    @Test
    fun `nothing gets outside at any moment while vpns are switched and fail`() = runBlocking {
        var looks = 0
        for (seed in 1..SWITCHES) {
            val r = Random(seed)
            put(r.setup().let { s -> s.copy(vpns = s.vpns.map { it.copy(up = true) }) })
            // what the tunnel holds; the start of a VPN may fail, and nobody is told
            val tunnel = now.vpns.filter { it.on }.map { it.id }.toMutableSet()
            val between = mutableListOf<String>()
            val done = mutableListOf<String>()
            coEvery { VpnController.addWireGuardProxy(any(), any()) } coAnswers {
                between += road(tunnel)
                if (r.often(75)) tunnel += firstArg<String>().drop(2).toInt()
                between += road(tunnel)
            }
            coEvery { VpnController.removeWireGuardProxy(any()) } coAnswers {
                tunnel -= firstArg<Int>()
                between += road(tunnel)
            }
            repeat(6) {
                val start = "$now"
                // held to a VPN: it stays inside even when every VPN is down
                val heldBefore = road(emptySet()) != OUTSIDE
                val before = road(tunnel)
                between.clear()
                val id = 1 + r.nextInt(VPNS)
                val entry = WireguardManager.getConfigFilesById(id)!!
                when (r.nextInt(5)) {
                    0 -> { done += "one $id"; WireguardManager.switchOneWireGuard(id) }
                    1 -> { done += "on $id"; WireguardManager.enableConfig(entry) }
                    2 -> { done += "off $id"; WireguardManager.disableConfig(entry) }
                    3 -> { done += "wait $id"; WireguardManager.updateLockdownConfig(id, !entry.isLockdown) }
                    else -> {
                        val uses = (1..VPNS).filter { r.nextBoolean() }.associateWith { WireguardManager.Use(r.often(60), r.often(40), r.often(50)) }
                        done += "uses $uses"
                        WireguardManager.setUses(uses)
                    }
                }
                val heldAfter = road(emptySet()) != OUTSIDE
                val after = road(tunnel)
                looks += between.size
                val leaked = OUTSIDE in between
                // held both before and after: no moment in between may let it out
                if (heldBefore && heldAfter && (leaked || after == OUTSIDE)) fail("run $seed, held but outside: $between, $done\n$start")
                // not held, but inside before and after: going outside in between is a gap as well
                if (leaked && before != OUTSIDE && after != OUTSIDE && !(heldBefore xor heldAfter)) fail("run $seed, a gap: $before $between $after, $done\n$start")
            }
        }
        assertTrue("only $looks moments seen", looks > SWITCHES * 3)
    }

    companion object {
        private const val APP = 10123
        private const val OTHER = 10124
        private const val IP = "203.0.113.7"
        private const val SITE = "www.example.com"
        private const val OUTSIDE = "outside"
        private const val WAITS = "waits"
        private const val VPNS = 4
        private const val SETUPS = 3000
        private const val SWITCHES = 400
    }
}
