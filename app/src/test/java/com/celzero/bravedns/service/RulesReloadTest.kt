/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.database.CustomDomainRepository
import com.celzero.bravedns.database.CustomIp
import com.celzero.bravedns.database.CustomIpRepository
import com.celzero.bravedns.service.IpRulesManager.IpRuleStatus
import com.celzero.bravedns.shadows.ShadowBackend
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.firestack.backend.IpTree
import com.celzero.firestack.backend.RadixTree
import inet.ipaddr.IPAddressString
import io.mockk.coEvery
import io.mockk.mockk
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rules while they are changed or read again; the trees behave like the ones of the engine. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [ShadowBackend::class])
class RulesReloadTest {
    private val uid = 10150
    private val ip = "192.0.2.7"
    private val ips = mutableListOf<CustomIp>()
    private val ipDb = mockk<CustomIpRepository>(relaxed = true)
    private val domainDb = mockk<CustomDomainRepository>(relaxed = true)

    /** Values as csv for each range; "like" compares how a value begins, as the engine does. */
    private class Ranges {
        val map = LinkedHashMap<String, List<String>>()
        private fun key(k: String) = IPAddressString(k).address.toPrefixBlock().toCanonicalString().substringBefore("/32")
        fun add(k: String, v: String) { map[key(k)] = map[key(k)].orEmpty() - v + v }
        fun drop(k: String, like: String) { map[key(k)] = map[key(k)].orEmpty().filterNot { it.startsWith(like) } }
        fun at(k: String, like: String) = map[key(k)].orEmpty().filter { it.startsWith(like) }.joinToString(",")
        fun around(k: String, like: String) = map.entries
            .filter { IPAddressString(it.key).address.contains(IPAddressString(k).address) }
            .sortedBy { IPAddressString(it.key).address.networkPrefixLength ?: 32 }
            .flatMap { it.value }.filter { it.startsWith(like) }.joinToString(",")
    }

    private fun ipTree(): IpTree {
        val r = Ranges()
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(IpTree::class.java)) { _, m, a ->
            when (m.name) {
                "add" -> r.add(a[0] as String, a[1] as String)
                "escLike" -> { r.drop(a[0] as String, a[1] as String); 1 }
                "getLike" -> r.at(a[0] as String, a[1] as String)
                "valuesLike" -> r.around(a[0] as String, a[1] as String)
                "len" -> r.map.size.toLong()
                "clear" -> r.map.clear()
                else -> error("not expected: ${m.name}")
            }
        } as IpTree
    }

    private fun radixTree(): RadixTree {
        val map = HashMap<String, String>()
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(RadixTree::class.java)) { _, m, a ->
            when (m.name) {
                "set" -> { map[a[0] as String] = a[1] as String; null }
                "get", "getAny" -> map[a[0] as String]
                "hasAny" -> map.containsKey(a[0] as String)
                "del" -> map.remove(a[0] as String) != null
                "len" -> map.size.toLong()
                "clear" -> { map.clear(); null }
                else -> error("not expected: ${m.name}")
            }
        } as RadixTree
    }

    private fun set(owner: Any, name: String, value: Any?) =
        owner::class.java.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)

    // koin fills in "by inject" once per process, so put the value into the lazy itself
    private fun inject(owner: Any, db: Any) {
        val lazy = owner.javaClass.getDeclaredField("db\$delegate").apply { isAccessible = true }.get(owner)!!
        set(lazy, "_value", db)
    }

    private fun uninject(owner: Any) {
        val lazy = owner.javaClass.getDeclaredField("db\$delegate").apply { isAccessible = true }.get(owner)!!
        set(lazy, "_value", Class.forName("kotlin.UNINITIALIZED_VALUE").getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null))
        // the first use forgets how to get the value
        val again = if (owner === IpRulesManager) { { GlobalContext.get().get<CustomIpRepository>() } } else { { GlobalContext.get().get<CustomDomainRepository>() } }
        set(lazy, "initializer", again)
    }

    @Before
    fun setUp() {
        ShadowBackend.ipTrees = ::ipTree
        ShadowBackend.radixTrees = ::radixTree
        inject(IpRulesManager, ipDb)
        inject(DomainRulesManager, domainDb)
        listOf("current" to IpRulesManager, "currentTrie" to DomainRulesManager, "currentTrustedTrie" to DomainRulesManager)
            .forEach { (field, owner) -> set(owner, field, null) }
        coEvery { ipDb.getIpRules() } answers { ips.toList() }
        coEvery { ipDb.getCustomIpDetail(any(), any(), any()) } returns null
    }

    @After
    fun tearDown() {
        ShadowBackend.reset()
        uninject(IpRulesManager)
        uninject(DomainRulesManager)
        listOf("current" to IpRulesManager, "currentTrie" to DomainRulesManager, "currentTrustedTrie" to DomainRulesManager)
            .forEach { (field, owner) -> set(owner, field, null) }
    }

    private fun rule(uid: Int, port: Int, status: IpRuleStatus, address: String = ip) =
        IpRulesManager.buildCustomIpRule(uid, address, port, status)

    @Test
    fun `a change for port 80 leaves the rule for port 8080 alone`() = runTest {
        ips += rule(uid, 80, IpRuleStatus.BLOCK)
        ips += rule(uid, 8080, IpRuleStatus.BLOCK)
        IpRulesManager.load()

        IpRulesManager.updateTrust(ips[0])
        assertEquals(IpRuleStatus.TRUST, IpRulesManager.hasRule(uid, ip, 80))
        assertEquals(IpRuleStatus.BLOCK, IpRulesManager.hasRule(uid, ip, 8080))

        IpRulesManager.removeIpRule(uid, ip, 80)
        assertEquals(IpRuleStatus.NONE, IpRulesManager.hasRule(uid, ip, 80))
        assertEquals(IpRuleStatus.BLOCK, IpRulesManager.hasRule(uid, ip, 8080))
    }

    @Test
    fun `the address comes before a range, and the port before any port`() = runTest {
        ips += rule(uid, 0, IpRuleStatus.BLOCK, "192.0.2.0/24")
        ips += rule(uid, 443, IpRuleStatus.TRUST, "192.0.2.0/24")
        ips += rule(uid, 0, IpRuleStatus.BYPASS_UNIVERSAL)
        IpRulesManager.load()

        assertEquals(IpRuleStatus.BYPASS_UNIVERSAL, IpRulesManager.hasRule(uid, ip, 443))
        assertEquals(IpRuleStatus.TRUST, IpRulesManager.hasRule(uid, "192.0.2.8", 443))
        assertEquals(IpRuleStatus.BLOCK, IpRulesManager.hasRule(uid, "192.0.2.8", 80))
        assertEquals(IpRuleStatus.NONE, IpRulesManager.hasRule(uid, "192.0.3.8", 80))
        assertEquals(IpRuleStatus.NONE, IpRulesManager.hasRule(uid + 1, ip, 80))
    }

    @Test
    fun `rules hold while all are read again, and a change meanwhile is not lost`() = runTest {
        ips += rule(uid, 0, IpRuleStatus.BLOCK)
        IpRulesManager.load()

        val gate = CompletableDeferred<Unit>()
        var reads = 0
        coEvery { ipDb.getIpRules() } coAnswers {
            val now = ips.toList()
            if (reads++ == 0) gate.await()
            now
        }
        val reload = async { IpRulesManager.load() }
        runCurrent()
        assertEquals(IpRuleStatus.BLOCK, IpRulesManager.hasRule(uid, ip, 443))

        val added = rule(uid, 0, IpRuleStatus.BLOCK, "192.0.2.9")
        ips += added
        IpRulesManager.updateBlock(added)
        gate.complete(Unit)
        reload.await()

        assertEquals(2, reads)
        assertEquals(IpRuleStatus.BLOCK, IpRulesManager.hasRule(uid, ip, 443))
        assertEquals(IpRuleStatus.BLOCK, IpRulesManager.hasRule(uid, "192.0.2.9", 443))
    }

    @Test
    fun `deleting the rules of apps keeps those for all apps`() = runTest {
        ips += rule(uid, 0, IpRuleStatus.BLOCK)
        ips += rule(UID_EVERYBODY, 0, IpRuleStatus.BLOCK)
        IpRulesManager.load()
        coEvery { ipDb.deleteAllAppsRules() } answers { ips.removeAll { it.uid != UID_EVERYBODY } }

        IpRulesManager.deleteAllAppsRules()
        assertEquals(IpRuleStatus.NONE, IpRulesManager.hasRule(uid, ip, 443))
        assertEquals(IpRuleStatus.BLOCK, IpRulesManager.hasRule(UID_EVERYBODY, ip, 443))
    }

    @Test
    fun `every address of an answer is looked at for port rules`() = runTest {
        ips += rule(uid, 443, IpRuleStatus.TRUST)
        IpRulesManager.load()
        assertTrue(IpRulesManager.isPortRuleSetForIp("198.51.100.1,$ip", uid))
        assertFalse(IpRulesManager.isPortRuleSetForIp("198.51.100.1", uid))
    }

    @Test
    fun `website rules hold while all are read again`() = runTest {
        val blocked = DomainRulesManager.buildCustomDomain(
            "ads.example.com", uid, "", DomainRulesManager.DomainType.DOMAIN, DomainRulesManager.Status.BLOCK, "", ""
        )
        coEvery { domainDb.getAllCustomDomains() } returns listOf(blocked)
        DomainRulesManager.load()

        val meanwhile = mutableListOf<DomainRulesManager.Status>()
        coEvery { domainDb.getAllCustomDomains() } answers {
            meanwhile += DomainRulesManager.status("ads.example.com", uid)
            listOf(blocked)
        }
        DomainRulesManager.load()
        assertEquals(listOf(DomainRulesManager.Status.BLOCK), meanwhile)
        assertEquals(DomainRulesManager.Status.BLOCK, DomainRulesManager.status("ads.example.com", uid))
    }
}
