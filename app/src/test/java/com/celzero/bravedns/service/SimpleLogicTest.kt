/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Application
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.service.WireguardManager.Use
import com.celzero.bravedns.service.LeakTest.Verdict
import com.celzero.bravedns.service.SimpleMode.Blocking
import com.celzero.bravedns.service.SimpleMode.VpnFor
import com.celzero.bravedns.service.WhyBlocked.Cause
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.firestack.backend.Backend
import io.mockk.*
import kotlinx.coroutines.runBlocking
import com.celzero.bravedns.ui.compose.simple.joinedAtDots
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SimpleLogicTest {
    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun `a shared page becomes the name of its website`() {
        assertEquals("netflix.com", Roads.siteOf("https://www.Netflix.com/browse?x=1"))
        assertEquals("news.example.com", Roads.siteOf("Read this: https://news.example.com/a#b and tell me"))
        assertEquals("example.com", Roads.siteOf("*.example.com"))
        assertEquals("example.com", Roads.siteOf("https://me:pw@example.com:8443/x"))
        listOf("", "hello", "hello there.", "https://", "two words.com").forEach { assertNull(it, Roads.siteOf(it)) }
    }

    @Test
    fun `a space that the keyboard puts after a dot does no harm`() {
        assertEquals("example.com", Roads.siteOf(joinedAtDots("www. example. com ")))
        assertNull(Roads.siteOf(joinedAtDots("two words.com")))
    }

    @Test
    fun `an idle vpn runs, an unknown one does not`() {
        assertEquals(Road.State.RUNS, Roads.stateOf(Backend.TZZ))
        assertEquals(Road.State.STARTING, Roads.stateOf(Backend.TUP))
        assertEquals(Road.State.DOWN, Roads.stateOf(null as Int?))
        assertEquals(Road.State.DOWN, Roads.stateOf(Backend.TNT))
    }

    @Test
    fun `a vpn whose server never answered is not said to run`() {
        val answered = 1_767_000_000_000
        for (status in listOf(Backend.TOK, Backend.TZZ, Backend.TUP, Backend.TNT, Backend.TKO)) {
            assertEquals("$status, just started", Road.State.STARTING, Roads.stateOf(status, 0, 5_000, 296))
            assertEquals("$status, asked and asked", Road.State.DOWN, Roads.stateOf(status, 0, 30_000, 592))
            assertEquals("$status, an hour later", Road.State.DOWN, Roads.stateOf(status, 0, 3_600_000, 9_000))
            assertEquals("$status, it has answered", Roads.stateOf(status), Roads.stateOf(status, answered, 3_600_000, 9_000))
        }
        assertEquals("nothing was sent yet", Road.State.STARTING, Roads.stateOf(Backend.TZZ, 0, 3_600_000, 0))
        for (status in listOf(null, Backend.TPU, Backend.END)) assertEquals("$status", Road.State.DOWN, Roads.stateOf(status, 0, 5_000, 0))
    }

    private fun choices(vararg ids: String) = ids.map { Blocklists.Choice(it, optimized = true) }

    @Test
    fun `a level is recognised by its lists, also with others on top`() {
        assertEquals(Blocking.OFF, SimpleMode.blockingOf(emptyList()))
        val (light, balanced, strict) = if (BuildConfig.AD_BLOCKING) listOf("hz_light", "hz_pro", "hz_proplus") else listOf("hz_tifmini", "hz_tifmed", "hz_tif")
        assertEquals(Blocking.LIGHT, SimpleMode.blockingOf(choices(light)))
        assertEquals(Blocking.BALANCED, SimpleMode.blockingOf(choices(balanced, "something")))
        assertEquals(Blocking.STRICT, SimpleMode.blockingOf(choices(strict, if (BuildConfig.AD_BLOCKING) "hz_tifmini" else "hz_fake")))
        assertNull(SimpleMode.blockingOf(choices("something")))
        Blocking.entries.flatMap { it.lists.keys }.forEach { id -> assertTrue(id, BlocklistCatalog.all.any { it.id == id }) }
    }

    @Test
    fun `banks are suggested, shops that sell purchases are not`() {
        listOf("com.chase.sig.android", "com.akbank.android", "com.ykb.bankasi", "com.netflix.mediaclient").forEach { assertTrue(it, SimpleMode.dislikesVpns(it)) }
        listOf("com.example.purchase", "com.whatsapp", "org.mozilla.firefox").forEach { assertFalse(it, SimpleMode.dislikesVpns(it)) }
    }

    private fun vpn(id: Int, active: Boolean, catchAll: Boolean = false, lockdown: Boolean = false, one: Boolean = false) =
        mockk<WgConfigFilesImmutable>(relaxed = true) {
            every { this@mockk.id } returns id
            every { name } returns "vpn$id"
            every { isActive } returns active
            every { isCatchAll } returns catchAll
            every { isLockdown } returns lockdown
            every { oneWireGuard } returns one
        }

    private fun vpns(vararg all: WgConfigFilesImmutable, busy: Set<String> = emptySet(), stop: Boolean = true) {
        startKoin { modules(module { single { mockk<PersistentState>(relaxed = true) { every { stopWhenVpnDrops } returns stop } } }) }
        mockkObject(WireguardManager, Roads, VpnController)
        every { WireguardManager.getAllMappings() } returns all.toList()
        coEvery { WireguardManager.canEnableProxy(any(), any()) } returns true
        coEvery { WireguardManager.setUses(any()) } just Runs
        every { VpnController.closeConnectionsIfNeeded(any<Int>(), any()) } just Runs
        coEvery { Roads.read() } returns RoadMap(true, all.map {
            Road("wg${it.id}", it.name, Road.State.RUNS, apps = if ("wg${it.id}" in busy) listOf(RoadApp(1, "a", "A")) else emptyList())
        })
    }

    @Test
    fun `only one vpn takes everything, and one that apps were given to runs on`() = runBlocking {
        vpns(vpn(1, true, catchAll = true, lockdown = true), vpn(2, true, catchAll = true), vpn(3, false), busy = setOf("wg1"))
        assertTrue(SimpleMode.setVpnFor(VpnFor.EVERYTHING, "wg3"))
        // all in one step: in between, connections would find no VPN and go outside
        coVerify(exactly = 1) { WireguardManager.setUses(mapOf(1 to Use(true, false, true), 2 to Use(false, false, false), 3 to Use(true, true, true))) }
        // the one that stops is not in the way of the one that starts
        coVerify { WireguardManager.canEnableProxy(3, setOf(2)) }
    }

    @Test
    fun `apps that waited for one vpn also wait for the next, even if that one ran without waiting`() = runBlocking {
        vpns(vpn(1, true, catchAll = true, lockdown = true), vpn(2, true), stop = false)
        assertTrue(SimpleMode.moveRest("wg2"))
        coVerify(exactly = 1) { WireguardManager.setUses(mapOf(1 to Use(false, false, true), 2 to Use(true, true, true))) }
    }

    @Test
    fun `where nothing waited, nothing waits afterwards`() = runBlocking {
        vpns(vpn(1, true, catchAll = true), vpn(2, true), vpn(3, true, lockdown = true), stop = false)
        assertTrue(SimpleMode.moveRest("wg2"))
        coVerify(exactly = 1) { WireguardManager.setUses(mapOf(1 to Use(false, false, false), 2 to Use(true, true, false))) }
    }

    @Test
    fun `none switches off all vpns, also their kill switch`() = runBlocking {
        vpns(vpn(1, true, lockdown = true), vpn(2, false))
        assertTrue(SimpleMode.setVpnFor(VpnFor.NOTHING, null))
        coVerify(exactly = 1) { WireguardManager.setUses(mapOf(1 to Use(false, false, false))) }
    }

    @Test
    fun `a vpn that cannot run is reported, and the one that runs goes on`() = runBlocking {
        vpns(vpn(1, false), vpn(2, true, catchAll = true))
        coEvery { WireguardManager.canEnableProxy(1, any()) } returns false
        assertFalse(SimpleMode.setVpnFor(VpnFor.EVERYTHING, "wg1"))
        assertFalse(SimpleMode.setVpnFor(VpnFor.EVERYTHING, "wg9"))
        coVerify(exactly = 0) { WireguardManager.setUses(any()) }
    }

    private fun row(target: String, cause: Cause, last: Long, uid: Int = 10001) =
        WhyBlocked.Row(uid, "p", "P", WhyBlocked.Item(target, true, cause, "", 1, last))

    @Test
    fun `the newest reason counts, and the newest app comes first`() {
        val apps = WhyBlocked.group(listOf(row("a.com", Cause.LIST, 1), row("a.com", Cause.RULE, 5), row("b.com", Cause.LIST, 3), row("c.com", Cause.LIST, 9, 10002)))
        assertEquals(listOf(10002, 10001), apps.map { it.uid })
        assertEquals(listOf("a.com", "b.com"), apps[1].items.map { it.target })
        assertEquals(Cause.RULE, apps[1].items[0].cause)
        assertEquals(2, apps[1].items[0].times)
    }

    @Test
    fun `rules that block have a cause that can be acted on`() {
        assertEquals(Cause.VPN, WhyBlocked.causeOf(FirewallRuleset.RULE17.id))
        assertEquals(Cause.APP, WhyBlocked.causeOf(FirewallRuleset.RULE1.id))
        assertEquals(Cause.LIST, WhyBlocked.causeOf(FirewallRuleset.RULE2G.id))
        assertNull(WhyBlocked.causeOf("nothing like that"))
        val byLists = WhyBlocked.Item("1.2.3.4", false, Cause.LIST, "", 1, 1)
        assertFalse(WhyBlocked.canAllow(10001, byLists, true))
        assertFalse(WhyBlocked.canAllow(UID_EVERYBODY, byLists.copy(cause = Cause.APP), true))
    }

    @Test
    fun `timed rules survive being written down, and nonsense is no rule`() {
        val rules = listOf(TimedRules.Timed("a.com", 10001, 5L, null), TimedRules.Timed("b.com", UID_EVERYBODY, 7L, 1))
        assertEquals(rules, TimedRules.read(TimedRules.write(rules)))
        assertEquals(emptyList<TimedRules.Timed>(), TimedRules.read("[{"))
        assertEquals(emptyList<TimedRules.Timed>(), TimedRules.read(""))
    }

    @Test
    fun `whatever goes outside a vpn that should wait is a leak`() {
        val waits = Road("wg1", "", Road.State.RUNS, waits = true)
        assertEquals(Verdict.WAITS, LeakTest.judge(listOf("wg1"), waits))
        assertEquals(Verdict.WAITS, LeakTest.judge(listOf(Backend.Block), waits))
        assertEquals(Verdict.LEAKS, LeakTest.judge(emptyList(), waits))
        assertEquals(Verdict.OTHER_VPN, LeakTest.judge(listOf("wg1", "wg2"), waits))
        listOf(Backend.Exit, Backend.Base, Backend.Auto).forEach {
            assertEquals(Verdict.LEAKS, LeakTest.judge(listOf("wg1", it), waits))
            assertEquals(Verdict.LET_OUT, LeakTest.judge(listOf(it), waits.copy(waits = false)))
        }
    }

    /** A proxy as the engine runs it; [reply] is what it says when asked to connect. */
    private fun proxy(reply: Int, answers: Boolean, test: (Int) -> Unit) = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
        thread {
            runCatching {
                server.accept().use { s ->
                    val i = DataInputStream(s.getInputStream())
                    val o = s.getOutputStream()
                    i.skipBytes(3); o.write(byteArrayOf(5, 2))
                    i.readByte(); repeat(2) { i.readFully(ByteArray(i.readUnsignedByte())) }
                    o.write(byteArrayOf(1, 0))
                    i.readFully(ByteArray(10))
                    o.write(byteArrayOf(5, reply.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
                    val q = ByteArray(i.readUnsignedShort()).also(i::readFully)
                    if (answers) o.write(byteArrayOf(0, q.size.toByte()) + q)
                }
            }
        }
        test(server.localPort)
    }

    @Test
    fun `a lookup through the proxy counts only when its own answer comes back`() {
        proxy(0, true) { assertTrue(LeakTest.isAnswered(it, "abc", "secret")) }
        proxy(0, false) { assertFalse(LeakTest.isAnswered(it, "abc", "secret")) }
        proxy(5, true) { assertFalse(LeakTest.isAnswered(it, "abc", "secret")) }
    }

    @Test
    fun `the state on the home screen reads like a sentence`() {
        val en = java.util.Locale.ENGLISH
        val say = { text: String -> com.celzero.bravedns.ui.compose.home.inSentence(text, en) }
        assertEquals("Protected with WireGuard & private DNS", say("protected with wireguard & private dns"))
        assertEquals("Protected with Tor", say("protected with tor"))
        assertEquals("DNS error", say("dns error"))
        assertEquals("No network", say("no network"))
        assertEquals("", say(""))
    }
}
