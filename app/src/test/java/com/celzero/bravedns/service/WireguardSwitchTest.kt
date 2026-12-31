/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.wireguard.WgInterface
import java.util.Optional
import com.celzero.bravedns.wireguard.WgHopManager
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.WgConfigFiles
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.database.WgConfigFilesRepository
import com.celzero.bravedns.database.WgHopMap
import com.celzero.bravedns.database.WgHopMapRepository
import com.celzero.bravedns.service.WireguardManager.Use
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.bravedns.wireguard.Config
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArraySet

/** One VPN taking over from another: no connection may find neither of them. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28])
class WireguardSwitchTest {
    /** What the tunnel knows, and what was seen each time it changed. */
    private val tunnel = linkedSetOf<Int>()
    private val seen = mutableListOf<List<Int>>()

    private fun field(name: String) = WireguardManager::class.java.getDeclaredField(name).apply { isAccessible = true }

    private fun vpn(id: Int, active: Boolean = false, one: Boolean = false, catchAll: Boolean = false, split: Boolean = false) =
        WgConfigFilesImmutable(id, "vpn$id", "/none", "", active, catchAll, false, one, false, true, false, "", split)

    @Suppress("UNCHECKED_CAST")
    private fun vpns(vararg all: WgConfigFilesImmutable) {
        field("mappings").set(WireguardManager, all.toList())
        val configs = field("configs").get(WireguardManager) as CopyOnWriteArraySet<Config>
        configs.clear()
        all.forEach { m -> configs.add(mockk(relaxed = true) { every { getId() } returns m.id; every { getName() } returns m.name }) }
        tunnel.addAll(all.filter { it.isActive }.map { it.id })
    }

    private fun active() = WireguardManager.getAllMappings().filter { it.isActive }.map { it.id }

    @Before
    fun setUp() {
        startKoin {
            modules(module {
                single { mockk<PersistentState>(relaxed = true) }
                single { mockk<WgConfigFilesRepository>(relaxed = true) }
                single { mockk<WgHopMapRepository>(relaxed = true) }
                single { mockk<AppConfig>(relaxed = true) }
                single<android.content.Context> { mockk(relaxed = true) }
            })
        }
        // the first use reads the (empty) database in the background; done before the test begins
        runBlocking { WireguardManager.load(forceRefresh = true) }
        mockkObject(VpnController, ProxyManager)
        every { ProxyManager.getUidsForProxy(any()) } returns setOf(10001)
        every { VpnController.closeConnectionsIfNeeded(any(), any()) } just Runs
        coEvery { VpnController.notifyConnectionMonitor(any()) } just Runs
        coEvery { VpnController.addWireGuardProxy(any(), any()) } coAnswers {
            delay(5)
            tunnel.add(firstArg<String>().removePrefix("wg").toInt())
            seen.add(active())
        }
        coEvery { VpnController.removeWireGuardProxy(any()) } coAnswers {
            delay(5)
            tunnel.remove(firstArg<Int>())
            seen.add(active())
        }
    }

    @After
    fun tearDown() {
        vpns()
        unmockkAll()
        stopKoin()
    }

    @Test
    fun `the one vpn for everything is replaced in one step`() = runBlocking {
        vpns(vpn(1, active = true, one = true, split = true), vpn(2, split = true))
        assertTrue(WireguardManager.switchOneWireGuard(2))
        assertEquals(2, WireguardManager.getOneWireGuardProxyId())
        // held to be a full one until the tunnel knows better, so nothing is let outside meanwhile
        assertFalse(WireguardManager.isOneWgSplitProxy(2))
        assertEquals(setOf(2), tunnel)
        assertTrue(seen.toString(), seen.isNotEmpty() && seen.all { it == listOf(2) })
        coVerifyOrder {
            VpnController.addWireGuardProxy("wg2", any())
            VpnController.removeWireGuardProxy(1)
            VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, any())
        }
    }

    private fun one() = WireguardManager.getOneWireGuardProxyId()

    private fun mayRun() {
        mockkObject(WireguardManager)
        every { WireguardManager.canEnableProxy(any(), any()) } returns true
    }

    @Test
    fun `off and on again, the one vpn for everything still takes everything`() = runBlocking {
        vpns(vpn(1, active = true, one = true), vpn(2))
        mayRun()
        assertTrue(Roads.toggle("wg1"))
        assertEquals(emptyList<Int>(), active())
        assertNull(one())
        assertTrue(Roads.toggle("wg1"))
        assertEquals(1, one())
        assertEquals(setOf(1), tunnel)
    }

    @Test
    fun `off and on again, a vpn with its own apps does not take the others`() = runBlocking {
        vpns(vpn(1, active = true), vpn(2))
        mayRun()
        repeat(2) { assertTrue(Roads.toggle("wg1")) }
        assertEquals(listOf(1), active())
        assertNull(one())
        assertFalse(Roads.toggle("wg9"))
        assertFalse(Roads.toggle(Roads.OUTSIDE))
    }

    @Test
    fun `once vpns ran side by side, none comes back as the one for everything`() = runBlocking {
        listOf<suspend () -> Unit>(
            { WireguardManager.enableConfig(vpn(2)) },
            { WireguardManager.setUse(2, active = true, catchAll = false, lockdown = false) },
            { WireguardManager.switchOneWireGuard(2) },
            { WireguardManager.disableAllActiveConfigs(forGood = true) }
        ).forEach { start ->
            vpns(vpn(1, active = true, one = true), vpn(2))
            mayRun()
            WireguardManager.disableConfig(vpn(1))
            start()
            WireguardManager.disableConfig(vpn(2))
            assertTrue(Roads.toggle("wg1"))
            assertEquals(listOf(1), active())
            assertNull(one())
        }
    }

    @Test
    fun `the one that is off starts as an ordinary vpn when it is switched on among the others`() = runBlocking {
        vpns(vpn(1, one = true), vpn(2))
        WireguardManager.enableConfig(vpn(1, one = true))
        assertEquals(listOf(1), active())
        assertNull(one())
        // asked again while it runs, it stays what it is
        WireguardManager.switchOneWireGuard(1)
        WireguardManager.enableConfig(vpn(1))
        assertEquals(1, one())
    }

    @Test
    fun `while no vpn runs, the way they ran last counts, then what they have of their own`() = runBlocking {
        mockkObject(Roads)
        fun has(vararg apps: RoadApp) {
            coEvery { Roads.read() } returns RoadMap(true, listOf(Road("wg1", "vpn1", Road.State.OFF, apps = apps.toList())))
        }
        val app = RoadApp(10001, "org.example", "Example")
        has(app)
        vpns(vpn(1), vpn(2))
        assertTrue(Roads.sideBySide())
        vpns(vpn(1, one = true), vpn(2))
        assertFalse(Roads.sideBySide())
        has()
        vpns(vpn(1), vpn(2))
        assertFalse(Roads.sideBySide())
        vpns(vpn(1, catchAll = true), vpn(2))
        assertTrue(Roads.sideBySide())
        vpns(vpn(1, active = true), vpn(2))
        assertTrue(Roads.sideBySide())
        vpns(vpn(1, active = true, one = true), vpn(2))
        assertFalse(Roads.sideBySide())
    }

    @Test
    fun `a vpn that another one goes through starts first`() = runBlocking {
        vpns(vpn(1), vpn(2))
        mockkObject(WgHopManager)
        every { WgHopManager.isAlreadyHop(any()) } answers { firstArg<String>() == "wg2" }
        WireguardManager.setUses(mapOf(1 to Use(true, false, false), 2 to Use(true, false, false)))
        coVerifyOrder {
            VpnController.addWireGuardProxy("wg2", any())
            VpnController.addWireGuardProxy("wg1", any())
        }
    }

    @Test
    fun `a vpn that is not there replaces nothing`() = runBlocking {
        vpns(vpn(1, active = true, one = true))
        assertFalse(WireguardManager.switchOneWireGuard(9))
        assertEquals(1, WireguardManager.getOneWireGuardProxyId())
        assertEquals(setOf(1), tunnel)
    }

    @Test
    fun `the new vpn is in the tunnel before anything is sent to it`() = runBlocking {
        vpns(vpn(1, active = true, catchAll = true), vpn(2))
        WireguardManager.setUses(mapOf(1 to Use(false, false, false), 2 to Use(true, true, true)))
        assertEquals(listOf(1), seen.first())
        assertTrue(seen.toString(), seen.drop(1).all { it == listOf(2) })
        assertEquals(setOf(2), tunnel)
        assertTrue(WireguardManager.getConfigFilesById(2)!!.run { isCatchAll && isLockdown })
    }

    @Test
    fun `open connections begin anew when their vpn starts, but only then`() = runBlocking {
        vpns(vpn(1), vpn(2, catchAll = true))
        WireguardManager.enableConfig(WireguardManager.getConfigFilesById(1)!!)
        verify(exactly = 1) { VpnController.closeConnectionsIfNeeded(10001, any()) }
        verify(exactly = 0) { VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, any()) }
        WireguardManager.enableConfig(WireguardManager.getConfigFilesById(2)!!)
        verify(exactly = 1) { VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, any()) }
        WireguardManager.enableConfig(WireguardManager.getConfigFilesById(2)!!)
        verify(exactly = 1) { VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, any()) }
    }

    @Test
    fun `only connections that have to change their road are closed`() = runBlocking {
        vpns(vpn(1), vpn(2, active = true, catchAll = true))
        // its own apps went over vpn 2 until now
        WireguardManager.setUses(mapOf(1 to Use(active = true, catchAll = false, lockdown = false)))
        verify(exactly = 1) { VpnController.closeConnectionsIfNeeded(10001, any()) }
        // nothing changed, so nothing is closed
        WireguardManager.setUses(mapOf(1 to Use(active = true, catchAll = false, lockdown = false)))
        verify(exactly = 1) { VpnController.closeConnectionsIfNeeded(any(), any()) }
        // what went outside while the vpn was down has to stop
        WireguardManager.setUses(mapOf(1 to Use(active = true, catchAll = false, lockdown = true)))
        verify(exactly = 2) { VpnController.closeConnectionsIfNeeded(10001, any()) }
        verify(exactly = 0) { VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, any()) }
        // the rest moves from one to the other
        WireguardManager.setUses(mapOf(1 to Use(true, true, true), 2 to Use(true, false, false)))
        verify(exactly = 1) { VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, any()) }
    }

    @Test
    fun `a switch is finished even when the tile or screen that asked for it is gone`() = runBlocking {
        vpns(vpn(1, active = true, catchAll = true), vpn(2))
        val asked = launch(Dispatchers.Default) {
            WireguardManager.setUses(mapOf(1 to Use(false, false, false), 2 to Use(true, true, true)))
        }
        while (seen.isEmpty()) delay(1)
        asked.cancelAndJoin()
        assertEquals(listOf(2), active())
        assertEquals(setOf(2), tunnel)
        verify(exactly = 1) { VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, any()) }
    }

    @Test
    fun `an app gets its new vpn before it loses the old one`() = runBlocking {
        vpns(vpn(1, active = true), vpn(2, active = true))
        mockkObject(FirewallManager)
        coEvery { FirewallManager.getPackageNamesByUid(10001) } returns listOf("a.b")
        coEvery { FirewallManager.setProxyExcluded(any(), any()) } just Runs
        every { ProxyManager.getProxyIdsForApp(10001, "a.b") } returns setOf("wg1", "wg2")
        coEvery { ProxyManager.addProxyToApp(any(), any(), any(), any()) } returns true
        coEvery { ProxyManager.removeProxyFromApp(any(), any(), any()) } just Runs
        assertTrue(Roads.moveApp(10001, "wg2"))
        coVerifyOrder {
            ProxyManager.addProxyToApp(10001, "a.b", "wg2", any())
            ProxyManager.removeProxyFromApp(10001, "a.b", "wg1")
            FirewallManager.setProxyExcluded(10001, false)
        }
        coVerify(exactly = 0) { ProxyManager.removeProxyFromApp(any(), any(), "wg2") }
    }

    @Test
    fun `a vpn started for one app waits when the owner wants vpns to wait`() = runBlocking {
        mockkObject(SimpleMode, WireguardManager)
        every { WireguardManager.canEnableProxy(1, any()) } returns true
        for ((simple, stop) in listOf(true to true, true to false, false to true)) {
            every { SimpleMode.isOn() } returns simple
            every { SimpleMode.stopsOnDrop() } returns stop
            vpns(vpn(1))
            assertTrue(Roads.turnOn("wg1"))
            // the detailed screens have a switch for each vpn, which stays as it is
            assertEquals("$simple $stop", simple && stop, WireguardManager.getAllMappings().single().isLockdown)
        }
    }

    @Test
    fun `vpns that are added while the app still reads the others take the place of none`() = runBlocking {
        vpns()
        val db = (field("db\$delegate").get(WireguardManager) as Lazy<*>).value as WgConfigFilesRepository
        val rows = mutableListOf(WgConfigFiles.fromImmutable(vpn(1)), WgConfigFiles.fromImmutable(vpn(7)))
        coEvery { db.getLastAddedConfigId() } answers { rows.maxOf { it.id } }
        coEvery { db.getWgConfigs() } coAnswers { rows.toList().also { delay(100) } }
        coEvery { db.isConfigAdded(any()) } answers { rows.find { it.id == firstArg<Int>() } }
        coEvery { db.insert(any()) } answers { rows.add(firstArg()); 1L }
        val config = Config.Builder().setInterface(mockk(relaxed = true)).build()
        mockkObject(Config.Companion)
        every { Config.parse(any<java.io.InputStream>()) } returns config
        mockkObject(WireguardConfigFileManager)
        coEvery { WireguardConfigFileManager.read(any()) } returns ByteArray(0)
        coEvery { WireguardConfigFileManager.write(any(), any(), any()) } returns java.io.File("/none")
        coEvery { WireguardConfigFileManager.sealIfPlain(any()) } just Runs

        val reading = launch(Dispatchers.Default) { WireguardManager.load(forceRefresh = true) }
        delay(20)
        val adding = listOf("A", "B").map { launch(Dispatchers.Default) { WireguardManager.addConfig(config, it) } }
        (adding + reading).forEach { it.join() }

        assertEquals(listOf(1, 7, 8, 9), WireguardManager.getAllMappings().map { it.id })
        assertEquals(setOf("vpn1", "vpn7", "A", "B"), WireguardManager.getAllMappings().map { it.name }.toSet())
        assertEquals(setOf("A", "B"), setOf(8, 9).map { WireguardManager.getConfigById(it)!!.getName() }.toSet())
        clearMocks(db)
    }

    @Test
    fun `the smallest packet size counts, also of a vpn that is off`() {
        vpns(vpn(1, active = true), vpn(2), vpn(3))
        fun size(id: Int, mtu: Optional<Int>) {
            val iface = mockk<WgInterface>(relaxed = true) { every { this@mockk.mtu } returns mtu }
            val config = WireguardManager.getConfigById(id)!!
            every { config.getInterface() } returns iface
        }
        size(1, Optional.of(1420))
        size(2, Optional.of(1320))
        size(3, Optional.empty())
        assertEquals(1320, WireguardManager.smallestMtu())
        size(2, Optional.of(1420))
        mockkObject(WgHopManager) {
            // what goes through another vpn is a packet inside a packet, and so on
            every { WgHopManager.hopOf(any()) } returns null
            assertEquals(1420, WireguardManager.smallestMtu())
            every { WgHopManager.hopOf(1) } returns 2
            assertEquals(1340, WireguardManager.smallestMtu())
            every { WgHopManager.hopOf(2) } returns 3
            assertEquals(1260, WireguardManager.smallestMtu())
            every { WgHopManager.hopOf(3) } returns 1
            WireguardManager.smallestMtu() // a circle comes to an end
        }
        vpns(vpn(3))
        size(3, Optional.empty())
        assertEquals(Int.MAX_VALUE, WireguardManager.smallestMtu())
    }

    @Test
    fun `waiting for the vpn in between reaches those that run through one, and only them`() {
        vpns(vpn(1, active = true), vpn(2, active = true), vpn(3), vpn(4, active = true))
        mockkObject(WgHopManager)
        every { WgHopManager.getMaps() } returns listOf(WgHopMap(1, "wg1", "wg2", true, ""), WgHopMap(2, "wg3", "wg2", true, ""))
        WireguardManager.setWaitForHop(false)
        coVerify(timeout = 5000, exactly = 1) { VpnController.addWireGuardProxy("wg1", force = true) }
        coVerify(exactly = 0) { VpnController.addWireGuardProxy(neq("wg1"), any()) }
        verify { org.koin.core.context.GlobalContext.get().get<PersistentState>().waitForHop = false }
    }

    @Test
    fun `whatever is asked last holds, however fast it is asked`() = runBlocking {
        vpns(vpn(1), vpn(2))
        repeat(15) { round ->
            val jobs = (1..6).map { n ->
                launch(Dispatchers.IO) {
                    val m = WireguardManager.getConfigFilesById(1 + n % 2)!!
                    if ((n + round) % 3 == 0) WireguardManager.disableConfig(m) else WireguardManager.enableConfig(m)
                }
            }
            jobs.forEach { it.join() }
            assertEquals("round $round", active().toSet(), tunnel.toSet())
        }
    }
}
