/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.os.SystemClock
import com.celzero.firestack.backend.Backend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class HomeDnsTest {
    private val home = HomeDns.Settings(enabled = true, server = "192.168.8.1:53", vpnId = 3)

    @Before @After
    fun reset() {
        HomeDns.setNearby(setOf("reset"))
        HomeDns.setNearby(emptySet())
        HomeDns.onAnswer(true)
    }

    private fun route(s: HomeDns.Settings = home, pids: String = Backend.Base, ssid: String? = null, mobile: Boolean = false, vpnUp: Boolean = true) =
        HomeDns.route(s, pids, ssid, mobile) { it == s.vpnId && vpnUp }

    @Test
    fun `addresses are accepted with or without port`() {
        assertEquals("192.168.8.1:53", HomeDns.parseServer(" 192.168.8.1 "))
        assertEquals("192.168.8.1:5353", HomeDns.parseServer("192.168.8.1:5353"))
        assertEquals("[fd00:0:0:0:0:0:0:1]:53", HomeDns.parseServer("fd00::1"))
        assertEquals("[fd00:0:0:0:0:0:0:1]:5353", HomeDns.parseServer("[fd00::1]:5353"))
        listOf("", "router.lan", "192.168.8", "192.168.8.0/24", "0.0.0.0", "127.0.0.1", "::1", "224.0.0.1", "192.168.8.1:0", "192.168.8.1:70000", "https://192.168.8.1")
            .forEach { assertNull(it, HomeDns.parseServer(it)) }
    }

    @Test
    fun `settings survive saving and nonsense turns it off`() {
        val s = home.copy(wifiNames = listOf("Home, sweet", "Attic"), strict = true)
        assertEquals(if (com.celzero.bravedns.BuildConfig.WIFI_NAMES) s else s.copy(wifiNames = emptyList()), HomeDns.read(HomeDns.write(s)))
        assertFalse(HomeDns.read(HomeDns.write(s.copy(server = "nowhere"))).enabled)
        assertFalse(HomeDns.read("{oops").enabled)
        assertFalse(HomeDns.read("").enabled)
    }

    @Test
    fun `home is where the router has the address of the server`() {
        assertEquals("wg3", route())
        HomeDns.setNearby(setOf("192.168.8.1"))
        assertEquals(Backend.Base, route())
        assertEquals("wg3", route(mobile = true))
        HomeDns.setNearby(setOf("192.168.1.1"))
        assertEquals("wg3", route())
        assertNull(route(vpnUp = false))
        assertNull(route(home.copy(vpnId = HomeDns.NO_VPN)))
    }

    @Test
    fun `named networks count instead of the address`() {
        val s = home.copy(wifiNames = listOf("Attic"), vpnId = HomeDns.NO_VPN)
        HomeDns.setNearby(setOf("192.168.8.1"))
        assertNull(route(s, ssid = "Hotel"))
        assertNull(route(s, ssid = null))
        assertEquals(Backend.Base, route(s, ssid = "attic"))
    }

    @Test
    fun `lookups of apps in another vpn stay there`() {
        HomeDns.setNearby(setOf("192.168.8.1"))
        assertNull(route(pids = "wg5"))
        assertNull(route(pids = "wg5,wg3"))
        assertNull(route(pids = Backend.Block))
        assertEquals("wg3", route(pids = "wg3"))
        assertEquals("wg3", route(pids = "wg3,wg5"))
    }

    @Test
    fun `off means off`() {
        HomeDns.setNearby(setOf("192.168.8.1"))
        assertNull(route(home.copy(enabled = false)))
    }

    @Test
    fun `usual server takes over for a minute when home is silent`() {
        HomeDns.setNearby(setOf("192.168.8.1"))
        HomeDns.onAnswer(false)
        assertEquals(Backend.Base, route())
        HomeDns.onAnswer(false)
        assertTrue(HomeDns.isResting())
        assertNull(route())
        assertEquals(Backend.Base, route(home.copy(strict = true)))

        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        assertFalse(HomeDns.isResting())
        assertEquals(Backend.Base, route())
    }

    @Test
    fun `failures elsewhere say nothing about a new network`() {
        HomeDns.onAnswer(false)
        HomeDns.onAnswer(false)
        HomeDns.setNearby(setOf("192.168.8.1"))
        assertEquals(Backend.Base, route())
        assertTrue(SystemClock.elapsedRealtime() >= 0)
    }

    @Test
    fun `an answer in between resets the count`() {
        HomeDns.onAnswer(false)
        HomeDns.onAnswer(true)
        HomeDns.onAnswer(false)
        assertFalse(HomeDns.isResting())
    }
}
