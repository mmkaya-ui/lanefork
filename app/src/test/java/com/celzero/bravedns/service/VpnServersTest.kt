/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Application
import com.celzero.bravedns.service.VpnServers.Service.*
import com.celzero.bravedns.wireguard.Config
import com.celzero.bravedns.wireguard.InetNetwork
import com.celzero.bravedns.wireguard.Peer
import com.celzero.firestack.backend.WgKey
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as Setup

@RunWith(RobolectricTestRunner::class)
@Setup(sdk = [35], application = Application::class)
class VpnServersTest {
    private val k1 = "a".repeat(43) + "="
    private val k2 = "b".repeat(43) + "="

    private fun key(text: String) = mockk<WgKey> { every { base64() } returns text }

    private fun config(name: String, endpoint: String?, peers: Int = 1, secret: String? = null): Config {
        val all = (1..peers).map {
            Peer.Builder().addAllowedIp(InetNetwork.parse("0.0.0.0/0")).setPublicKey(key(k1)).setPersistentKeepalive(25)
                .apply { if (endpoint != null) parseEndpoint(endpoint); if (secret != null) setPreSharedKey(key(secret)) }.build()
        }
        return Config.Builder().setId(7).setName(name).setInterface(mockk(relaxed = true)).addPeers(all).build()
    }

    @Test
    fun `knows a file of the service by its server, and nothing else`() {
        assertEquals(SURFSHARK, VpnServers.serviceOf(config("x", "de-fra.prod.surfshark.com:51820")))
        assertEquals(SURFSHARK, VpnServers.serviceOf(config("x", "DE-FRA-st001.prod.surfshark.com:51820")))
        assertEquals(NORD, VpnServers.serviceOf(config("x", "de1556.nordvpn.com:51820")))
        assertEquals(IVPN, VpnServers.serviceOf(config("x", "de1.wg.ivpn.net:2049")))
        assertEquals(WINDSCRIBE, VpnServers.serviceOf(config("x", "fra-327-wg.whiskergalaxy.com:443")))
        assertEquals(AIR, VpnServers.serviceOf(config("x", "europe3.vpn.airdns.org:1637")))
        listOf("vpn.example.com:51820", "prod.surfshark.com.example.com:51820", "a.b.prod.surfshark.com:51820", "192.0.2.1:51820", null)
            .forEach { assertNull(it, VpnServers.serviceOf(config("x", it))) }
        assertNull("two servers", VpnServers.serviceOf(config("x", "de-fra.prod.surfshark.com:51820", peers = 2)))
        assertNull(VpnServers.serviceOf(null))
    }

    @Test
    fun `knows files that hold an address in the place of a name by what else is in them`() {
        fun of(address: String, dns: String, key: String = k1) = VpnServers.serviceOf(key, address.split(","), listOf(dns))
        assertEquals(MULLVAD, of("10.66.1.2/32,fc00:bbbb:bbbb:bb01::3:102/128", "10.64.0.1"))
        assertEquals(MULLVAD, of("10.127.1.2/32", "100.64.0.7"))
        assertEquals(NORD, of("10.5.0.2/32", "103.86.96.100"))
        assertEquals(IVPN, of("172.16.4.5/32,fd00:4956:504e:ffff::ac10:405/128", "172.16.0.1"))
        assertEquals(AIR, of("10.128.0.9/32", "10.128.0.1", "PyLCXAQT8KkM4T+dUsOQfn+Ub3pGxfGlxkIApuig+hk="))
        // a home network may well use such addresses
        assertNull(of("10.66.1.2/32", "10.66.1.1"))
        assertNull(of("10.128.1.2/32", "10.64.0.1"))
        assertNull(of("10.5.0.2/32", "10.5.0.1"))
    }

    @Test
    fun `every service of the picker is one that can be signed in to`() =
        VpnServers.Service.entries.forEach { s -> assertTrue(s.title, com.celzero.bravedns.ui.compose.wireguard.VpnProvider.entries.any { it.title == s.title }) }

    @Test
    fun `reads the list, in order, and drops what is not a server of the service`() {
        fun row(host: String, key: String, country: String, city: String, more: String = "") =
            """{"country":"$country","location":"$city","connectionName":"$host","pubKey":"$key"$more}"""
        val places = VpnServers.read(SURFSHARK, listOf(
            row("nl-ams.prod.surfshark.com", k1, "Netherlands", "Amsterdam", ""","load":18"""),
            row("de-fra.prod.surfshark.com", k2, "Germany", "Frankfurt am Main", ""","load":900"""),
            row("de-fra.prod.surfshark.com", k2, "Germany", "Frankfurt am Main"),
            row("evil.example.com", k1, "Germany", "Aachen"),
            row("x.prod.surfshark.com/../y", k1, "Germany", "Aachen"),
            row("de-ber.prod.surfshark.com", "short", "Germany", "Berlin"),
            row("de-ber.prod.surfshark.com", "", "Germany", "Berlin"), "null", "3"
        ).joinToString(",", "[", "]"))
        assertEquals(listOf("Frankfurt am Main", "Amsterdam"), places.map { it.city })
        assertEquals(listOf(null, 18), places.map { it.load })
        assertEquals(listOf("de-fra"), places[0].servers.map { it.name })
        VpnServers.Service.entries.forEach { s -> listOf("", "{}", "<html>", "[]").forEach { assertTrue("$s $it", VpnServers.read(s, it).isEmpty()) } }
    }

    @Test
    fun `reads the lists of the other services`() {
        val mullvad = VpnServers.read(MULLVAD, """[
            {"hostname":"se-got-wg-001","country_name":"Sweden","city_name":"Gothenburg","active":true,"ipv4_addr_in":"192.0.2.1","pubkey":"$k1"},
            {"hostname":"se-got-wg-002","country_name":"Sweden","city_name":"Gothenburg","active":true,"ipv4_addr_in":"192.0.2.2","pubkey":"$k2"},
            {"hostname":"se-got-wg-003","country_name":"Sweden","city_name":"Gothenburg","active":false,"ipv4_addr_in":"192.0.2.3","pubkey":"$k1"},
            {"hostname":"se-sto-wg-001","country_name":"Sweden","city_name":"Stockholm","active":true,"ipv4_addr_in":"evil.example.com","pubkey":"$k1"}]""").single()
        assertEquals(Triple("Gothenburg", 2, "se-got-wg-001"), Triple(mullvad.city, mullvad.count, mullvad.servers[0].name))

        val ivpn = VpnServers.read(IVPN, """{"servers":[
            {"hostnames":{"wireguard":"de1.wg.ivpn.net"},"is_active":true,"in_maintenance":false,"country":"Germany","city":"Frankfurt","load":36.67,"wg_public_key":"$k1"},
            {"hostnames":{"wireguard":"de2.wg.ivpn.net"},"is_active":true,"in_maintenance":false,"country":"Germany","city":"Frankfurt","load":12.1,"wg_public_key":"$k2"},
            {"hostnames":{"wireguard":"de3.wg.ivpn.net"},"is_active":true,"in_maintenance":true,"country":"Germany","city":"Frankfurt","load":1,"wg_public_key":"$k1"}]}""").single()
        assertEquals("the least busy one that works", "de2", ivpn.best()!!.name)

        val wind = VpnServers.read(WINDSCRIBE, """{"info":{},"data":[{"name":"Germany","groups":[
            {"city":"Frankfurt","wg_pubkey":"$k1","wg_endpoint":"fra-327-wg.whiskergalaxy.com","health":20,"nodes":[{}]},
            {"city":"Closed","wg_pubkey":"$k1","wg_endpoint":"xxx-1-wg.whiskergalaxy.com","nodes":[]}]}]}""").single()
        assertEquals(VpnServers.Server("fra-327-wg.whiskergalaxy.com", k1, "fra-327", 20), wind.servers.single())

        val air = VpnServers.read(AIR, """{"servers":[
            {"public_name":"Achernar","country_name":"Switzerland","location":"Zurich","currentload":96,"ip_v4_in1":"192.0.2.9","health":"ok"},
            {"public_name":"Broken","country_name":"Switzerland","location":"Bern","currentload":1,"ip_v4_in1":"192.0.2.8","health":"error"}]}""").single()
        assertEquals("192.0.2.9", air.servers.single().host)

        val nord = VpnServers.read(NORD, """[{"id":81,"name":"Germany","cities":[{"id":2181458,"name":"Berlin","serverCount":32}]}]""").single()
        assertEquals(listOf("Berlin", 32, 2181458), listOf(nord.city, nord.count, nord.ask))
        fun answer(host: String) = """[{"hostname":"$host","load":9,"technologies":[{"identifier":"openvpn_udp","metadata":[]},
            {"identifier":"wireguard_udp","metadata":[{"name":"public_key","value":"$k1"}]}]}]"""
        assertEquals(VpnServers.Server("de1556.nordvpn.com", k1, "de1556", 9), VpnServers.nordServer(answer("de1556.nordvpn.com")))
        assertNull(VpnServers.nordServer(answer("de1556.example.com")))
        assertNull(VpnServers.nordServer("[]"))
    }

    private fun place(vararg servers: VpnServers.Server) = VpnServers.Place("Amsterdam", "Netherlands", servers.toList())

    @Test
    fun `moving changes the server and its key, and nothing else`() {
        val server = VpnServers.Server("nl-ams.prod.surfshark.com", k2, "nl-ams", 18)
        val old = config("de-fra(1)", "de-fra.prod.surfshark.com:51820", secret = "s")
        val new = VpnServers.moved(old, server, listOf(place(server)), key(k2))
        assertEquals("AllowedIPs = 0.0.0.0/0\nEndpoint = nl-ams.prod.surfshark.com:51820\nPersistentKeepalive = 25\nPreSharedKey = s\nPublicKey = $k2\n",
            new.getPeers()!!.single().toWgQuickString())
        assertEquals(7, new.getId())
        assertSame(old.getInterface(), new.getInterface())
        assertEquals("nl-ams", new.getName())
        listOf("My VPN", "de-frankfurt", "Work").forEach {
            assertEquals(it, VpnServers.moved(config(it, "de-fra.prod.surfshark.com:51820"), server, emptyList(), key(k2)).getName())
        }
    }

    @Test
    fun `a file that goes in at one server and out at another becomes a plain one`() {
        val entry = VpnServers.Server("192.0.2.1", k2, "se-got-wg-001")
        val exit = VpnServers.Server("192.0.2.2", k1, "se-got-wg-002")
        val places = listOf(place(entry, exit))
        fun move(endpoint: String) = VpnServers.moved(config("se-got-wg-002", endpoint), entry, places, key(k2)).also { assertEquals("se-got-wg-001", it.getName()) }
            .getPeers()!!.single().getEndpoint().get()
        assertEquals("192.0.2.1:51820", move("192.0.2.1:3494"))
        assertEquals("a port that the user chose stays", "192.0.2.1:53", move("192.0.2.2:53"))
        assertEquals(places[0], VpnServers.placeOf(config("x", "192.0.2.2:53"), places))
        assertNull(VpnServers.placeOf(config("x", "192.0.2.7:53"), listOf(place(entry))))
    }
}
