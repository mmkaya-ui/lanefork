/*
 * Copyright 2026 RethinkDNS and its authors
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
package com.celzero.bravedns.service

import com.celzero.bravedns.shadows.ShadowBackend
import com.celzero.bravedns.wireguard.Peer
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.WgKey
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ip routes, the app kill switch's choice of tunnels, and keepalive. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [ShadowBackend::class])
class PrivateRulesTest {
    private val uid = 10150

    @Before
    fun setUp() {
        mockkObject(WireguardManager)
        every { WireguardManager.oneWireGuardEnabled() } returns false
    }

    @After
    fun tearDown() = unmockkObject(WireguardManager)

    // widest subnet first, as the engine returns them
    private fun rules(vararg v: String) = v.joinToString(Backend.Vsep)

    @Test
    fun `the narrowest subnet with a route wins`() {
        assertEquals("wg2", IpRulesManager.pickRoute(rules("$uid:0:0:wg1:", "$uid:0:0:wg2:"), uid, 443))
        // a narrower rule that only blocks or trusts does not hide the route of the wider one
        assertEquals("wg1", IpRulesManager.pickRoute(rules("$uid:0:0:wg1:", "$uid:0:2::"), uid, 443))
    }

    @Test
    fun `a route for a port applies to that port only`() {
        val csv = rules("$uid:443:0:wg1:", "$uid:0:0:wg2:")
        assertEquals("wg1", IpRulesManager.pickRoute(csv, uid, 443))
        assertEquals("wg2", IpRulesManager.pickRoute(csv, uid, 80))
        assertEquals("", IpRulesManager.pickRoute(rules("$uid:443:0:wg1:"), uid, 80))
    }

    @Test
    fun `routes of other apps are not used`() {
        assertEquals("", IpRulesManager.pickRoute(rules("10151:0:0:wg1:"), uid, 443))
        assertEquals("", IpRulesManager.pickRoute(null, uid, 443))
    }

    @Test
    fun `an app with its own tunnels never uses the all-apps ones`() {
        assertEquals(listOf("wg1"), AppKillSwitch.pick(listOf("wg1"), listOf("wg1", "wg9"), setOf("wg1")))
        assertEquals(emptyList<String>(), AppKillSwitch.pick(emptyList(), listOf("wg9"), setOf("wg1")))
    }

    @Test
    fun `an app without tunnels uses the all-apps ones`() {
        assertEquals(listOf("wg9"), AppKillSwitch.pick(emptyList(), listOf("wg9"), emptySet()))
    }

    @Test
    fun `in one-wireguard mode every app uses that tunnel`() {
        every { WireguardManager.oneWireGuardEnabled() } returns true
        assertEquals(listOf("wg3"), AppKillSwitch.pick(emptyList(), listOf("wg3"), setOf("wg1")))
    }

    @Test
    fun `keepalive reaches the engine only when it is not ignored`() = runTest {
        val key = mockk<WgKey>(relaxed = true) { every { hex() } returns "ab" }
        val peer = Peer.Builder().setPublicKey(key).setPersistentKeepalive(25).build()
        assertTrue("persistent_keepalive_interval=25" in peer.toWgUserspaceString(false))
        assertFalse("keepalive" in peer.toWgUserspaceString(isAmz = false, ignoreKeepalive = true))
    }
}
