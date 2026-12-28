/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.service.ForegroundApps.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateSharingTest {
    @Test
    fun `only the local network may use a shared vpn`() {
        listOf("192.168.49.7", "10.1.2.3", "172.16.0.1", "169.254.1.1", "100.64.0.9", "127.0.0.1", "fd00::5", "[fe80::1%ap0]")
            .forEach { assertTrue(it, GuestShare.isAllowedPeer(it)) }
        listOf("8.8.8.8", "100.128.0.1", "172.32.0.1", "2001:4860:4860::8888", "0.0.0.0", "::", "", "router.lan")
            .forEach { assertFalse(it, GuestShare.isAllowedPeer(it)) }
    }

    // times far apart from each other, since the object remembers the apps of the other tests
    @Test
    fun `an app counts as in use until its last screen is gone`() {
        val t = 1_000_000L
        fun Set<String>.mine() = filter { it.startsWith("a.") }.toSet()
        assertEquals(setOf("a.mail"), ForegroundApps.apply(listOf(Event(t, "a.mail", "Inbox", true))).mine())
        // the next screen of the same app shows before the first one is stopped
        assertEquals(setOf("a.mail"), ForegroundApps.apply(listOf(Event(t + 1, "a.mail", "Letter", true), Event(t + 2, "a.mail", "Inbox", false))).mine())
        // another app comes
        assertEquals(setOf("a.maps"), ForegroundApps.apply(listOf(Event(t + 9, "a.mail", "Letter", false), Event(t + 8, "a.maps", "Map", true))).mine())
        // the same log lines read a second time change nothing
        assertEquals(setOf("a.maps"), ForegroundApps.apply(listOf(Event(t + 1, "a.mail", "Letter", true), Event(t + 8, "a.maps", "Map", true))).mine())
        assertEquals(setOf("a.mail"), ForegroundApps.apply(listOf(Event(t + 20, "a.maps", "Map", false), Event(t + 19, "a.mail", "Letter", true))).mine())
    }
}
