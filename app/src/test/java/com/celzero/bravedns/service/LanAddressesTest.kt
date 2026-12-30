/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.service.LanAddresses.Address
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// what makes no sense is logged, and the log is android's
@RunWith(RobolectricTestRunner::class)
class LanAddressesTest {
    private val v4 = Address("10.111.222.3", 32)
    private val v6 = Address("fd66:f83a:c650::3", 128)

    @Test
    fun `an address may come with or without its prefix`() {
        assertEquals(Address("192.168.7.1", 24), LanAddresses.parse(" 192.168.7.1/24 ", v4))
        assertEquals(Address("192.168.7.1", 32), LanAddresses.parse("192.168.7.1", v4))
        assertEquals(Address("fd00::5", 64), LanAddresses.parse("fd00:0:0::5/64", v6))
    }

    @Test
    fun `whatever makes no sense is as good as not set`() {
        listOf("", "/", "/24", "abc", "1.2.3.4.5", "1.2.*.4", "fd00::1/64").forEach { assertEquals(it, v4, LanAddresses.parse(it, v4)) }
        assertEquals(v6, LanAddresses.parse("10.0.0.1/8", v6))
        listOf("10.0.0.1/99", "10.0.0.1/-1", "10.0.0.1/x", "10.0.0.1/").forEach { assertEquals(it, Address("10.0.0.1", 32), LanAddresses.parse(it, v4)) }
    }

    @Test
    fun `ports are written the way the engine reads them`() {
        assertEquals("10.111.222.3:53", v4.withPort(53))
        assertEquals("[fd66:f83a:c650::3]:53", v6.withPort(53))
        assertEquals("fd66:f83a:c650::3/128", "$v6")
    }
}
