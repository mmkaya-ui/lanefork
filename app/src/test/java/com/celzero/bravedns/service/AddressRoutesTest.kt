/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.service.AddressRoute.Mode
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

class AddressRoutesTest {
    private val uid = 10150

    private fun decide(
        spec: String,
        up: Set<String> = emptySet(),
        global: Boolean = false,
        strict: Boolean = false,
        universal: Boolean = false
    ) = AddressRoutes.decide(AddressRoute.parse(spec, universal), global, strict) { it in up }

    @Test
    fun `specs survive a round trip`() {
        listOf("direct", "wg1", "wg1+wg2", "wg1+direct", "!wg1", "!wg1+wg2", "removed").forEach {
            assertEquals(it, AddressRoute.parse(it)!!.encode())
        }
    }

    @Test
    fun `specs never contain characters the rule stores reserve`() {
        val routes = listOf(
            AddressRoute(Mode.VIA, listOf("wg1", "wg22"), true), AddressRoute(Mode.AVOID, listOf("wg1", "wg2")),
            AddressRoute(Mode.DIRECT), AddressRoute(Mode.VIA)
        )
        routes.forEach { r -> assertEquals("", r.encode().filter { it in ":,|" }) }
    }

    @Test
    fun `no route and unreadable avoid lists are no rule`() {
        listOf("", "  ", null, "!", "!foo").forEach { assertNull(AddressRoute.parse(it)) }
    }

    @Test
    fun `an unreadable via route blocks instead of vanishing`() {
        assertEquals(RouteDecision.Block, decide("something-else", up = setOf("wg1")))
    }

    @Test
    fun `via uses only tunnels that are up, in the order chosen`() {
        assertEquals(RouteDecision.Use(listOf("wg2", "wg1")), decide("wg2+wg1", up = setOf("wg1", "wg2")))
        assertEquals(RouteDecision.Use(listOf("wg1")), decide("wg2+wg1", up = setOf("wg1")))
    }

    @Test
    fun `via blocks when its tunnels are down even if others are up`() {
        assertEquals(RouteDecision.Block, decide("wg1", up = setOf("wg2")))
    }

    @Test
    fun `direct fallback applies only when tunnels are down and no kill switch forbids it`() {
        assertEquals(RouteDecision.Use(listOf("wg1")), decide("wg1+direct", up = setOf("wg1")))
        assertEquals(RouteDecision.Direct, decide("wg1+direct"))
        assertEquals(RouteDecision.Block, decide("wg1+direct", global = true))
        assertEquals(RouteDecision.Block, decide("wg1+direct", strict = true, universal = true))
    }

    @Test
    fun `global kill switch blocks direct routes`() {
        assertEquals(RouteDecision.Direct, decide("direct"))
        assertEquals(RouteDecision.Block, decide("direct", global = true))
    }

    @Test
    fun `an all-apps direct rule opens no hole in an app's kill switch`() {
        assertEquals(RouteDecision.Default(), decide("direct", strict = true, universal = true))
        assertEquals(RouteDecision.Direct, decide("direct", strict = true))
    }

    @Test
    fun `avoid leaves the rest to the app's own proxies`() {
        assertEquals(RouteDecision.Default(setOf("wg1", "wg2")), decide("!wg1+wg2", up = setOf("wg1", "wg2")))
    }

    @Test
    fun `the app's own rule beats the rule for all apps`() {
        val specs = mapOf(uid to "wg1", UID_EVERYBODY to "direct")
        assertEquals(AddressRoute(Mode.VIA, listOf("wg1")), AddressRoutes.resolve(uid) { specs[it].orEmpty() })
        assertEquals(AddressRoute(Mode.DIRECT, universal = true), AddressRoutes.resolve(uid + 1) { specs[it].orEmpty() })
        assertNull(AddressRoutes.resolve(uid) { "" })
    }

    @Test
    fun `a tunnel set for any name on a shared ip wins`() {
        assertEquals("wg1", AddressRoutes.pickSpec(listOf("", "direct", "wg1")))
        assertEquals("", AddressRoutes.pickSpec(listOf("", "direct")))
        assertEquals("direct", AddressRoutes.pickSpec(listOf("direct", "")))
        assertEquals("", AddressRoutes.pickSpec(emptyList()))
    }

    private fun rules(names: Map<String, String> = emptyMap(), ips: Map<String, String> = emptyMap(), test: () -> Unit) {
        mockkObject(DomainRulesManager, IpRulesManager)
        every { DomainRulesManager.getRoute(any(), any()) } answers { if (firstArg<Int>() == uid) names[secondArg()].orEmpty() else "" }
        every { IpRulesManager.getRoute(any(), any(), any()) } answers { if (firstArg<Int>() == uid) ips[secondArg()].orEmpty() else "" }
        try { test() } finally { unmockkObject(DomainRulesManager, IpRulesManager) }
    }

    @Test
    fun `a website keeps its tunnel when another one is named first`() = rules(mapOf("bank.example" to "wg1", "cdn.example" to "direct")) {
        fun mode(vararg names: String) = AddressRoutes.forFlow(uid, names.toList(), "1.2.3.4", 443)
        assertEquals(listOf("wg1"), mode("cdn.example", "bank.example")!!.tunnels)
        assertEquals(Mode.DIRECT, mode("cdn.example")!!.mode)
        assertNull(mode("other.example"))
        assertNull(mode())
    }

    @Test
    fun `a guessed name may send a connection into a tunnel, never outside`() = rules(
        mapOf("bank.example" to "wg1", "open.example" to "direct", "either.example" to "wg1+direct", "not1.example" to "!wg1"),
        mapOf("5.6.7.8" to "wg2")
    ) {
        fun guess(name: String, ip: String = "1.2.3.4") = AddressRoutes.forFlow(uid, emptyList(), ip, 443, listOf(name))
        assertEquals(listOf("wg1"), guess("bank.example")!!.tunnels)
        listOf("open.example", "either.example", "not1.example", "other.example").forEach { assertNull(it, guess(it)) }
        assertEquals("a rule for the address itself is no guess", listOf("wg2"), guess("bank.example", "5.6.7.8")!!.tunnels)
    }

    @Test
    fun `wildcards are tried from the narrowest to the widest`() {
        assertEquals(
            listOf("a.b.example.com", "*.b.example.com", "*.example.com", "*.com"),
            AddressRoutes.domainCandidates("A.b.example.com.")
        )
        assertEquals(listOf("localhost"), AddressRoutes.domainCandidates("localhost"))
        assertEquals(emptyList<String>(), AddressRoutes.domainCandidates(""))
    }

    @Test
    fun `deleting the last tunnel keeps the address blocked`() {
        val left = AddressRoute.parse("wg1")!!.without("wg1")!!
        assertEquals("removed", left.encode())
        assertEquals(RouteDecision.Block, decide(left.encode(), up = setOf("wg2")))
        assertEquals("wg2", AddressRoute.parse("wg1+wg2")!!.without("wg1")!!.encode())
        assertNull(AddressRoute.parse("!wg1")!!.without("wg1"))
    }

    @Test
    fun `the hotspot address is the one that was not there before`() {
        val wifi = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 20))
        val hotspot = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 49, 1))
        val before = mapOf("wlan0" to setOf(wifi))
        assertNull(GuestShare.newAddress(before, before))
        assertEquals(hotspot, GuestShare.newAddress(before, before + ("wlan1" to setOf(hotspot))))
    }

    @Test
    fun `wifi qr codes escape special characters`() {
        val s = GuestShare.Session("wg1", "home", "a;b", "p\\q:r\"", "192.168.49.1", 1, 2, "u", "secret")
        assertEquals("WIFI:T:WPA;S:a\\;b;P:p\\\\q\\:r\\\";;", s.wifiQr())
        assertEquals(false, s.toString().contains("secret") || s.toString().contains("p\\q"))
    }
}
