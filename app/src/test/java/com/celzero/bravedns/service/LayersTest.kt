/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.service.Layers.Lists
import com.celzero.bravedns.service.Layers.Rule
import com.celzero.bravedns.service.Layers.Step
import com.celzero.firestack.backend.Backend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayersTest {
    private val app = RoadApp(10101, "com.example.app", "App")
    private val one = Road("wg1", "One", Road.State.RUNS)
    private val two = Road("wg2", "Two", Road.State.DOWN)
    private val outside = Road(Roads.OUTSIDE, "", Road.State.RUNS)
    private val map = RoadMap(true, listOf(one, two, outside))

    private fun way(by: FirewallRuleset? = null, trusted: Boolean = false, listsOn: Boolean = true, site: String? = "example.com", ids: List<String> = listOf("wg1")) =
        Layers.wayOf(app, site, by != null, by, trusted, listsOn, "List:ads", Layers.roadsOf(ids, map))

    @Test
    fun `each reason for blocking ends at the step where it is set`() {
        assertEquals(Rule.APP to Step.RULES, way(FirewallRuleset.RULE1).let { it.rule to it.end() })
        assertEquals(Rule.SITE to Step.RULES, way(FirewallRuleset.RULE2E).let { it.rule to it.end() })
        assertEquals(Rule.SITE to Step.RULES, way(FirewallRuleset.RULE2H).let { it.rule to it.end() })
        assertEquals(Rule.SETTING to Step.RULES, way(FirewallRuleset.RULE3).let { it.rule to it.end() })
        // a block whose reason is not known is still a block
        assertEquals(Step.RULES, way(FirewallRuleset.RULE0).end())
        val listed = way(FirewallRuleset.RULE2G)
        assertEquals(listOf(Rule.NONE, Lists.LISTED, Step.LISTS, "List:ads"), listOf(listed.rule, listed.lists, listed.end(), listed.listNames))
    }

    @Test
    fun `the lists say what they did, and only then`() {
        assertEquals(Lists.CLEAR, way().lists)
        assertEquals(Lists.ASKED, way(site = null).lists)
        assertEquals(Lists.OFF, way(listsOn = false).lists)
        assertEquals(Rule.TRUSTED to Lists.SKIPPED, way(trusted = true).let { it.rule to it.lists })
        assertEquals("", way().listNames)
    }

    @Test
    fun `the first vpn that works carries it, and without one it waits or goes outside as told`() {
        assertEquals("wg1", way(ids = listOf("wg2", "wg1")).road()?.id)
        assertNull(way(ids = listOf("wg1")).road(broken = "wg1"))
        assertEquals(Step.VPN, way(ids = listOf("wg1")).end(broken = "wg1"))
        assertEquals(Roads.OUTSIDE, way(ids = listOf("wg1", Backend.Exit)).road(broken = "wg1")?.id)
        assertEquals(Step.VPN, way(ids = listOf("wg2")).end())
        assertEquals(Step.VPN, way(ids = listOf(Backend.Block)).end())
        // nothing behind "block" counts, and nothing said means outside
        assertTrue(Layers.roadsOf(listOf(Backend.Block, "wg1"), map).isEmpty())
        assertEquals(listOf(Roads.OUTSIDE), Layers.roadsOf(emptyList(), map).map { it.id })
        assertEquals("Orbot", Layers.roadsOf(listOf("ORBOT"), map).single().name)
        // what is stopped before the VPN stays stopped when that one fails
        assertEquals(Step.LISTS, way(FirewallRuleset.RULE2G).end(broken = "wg1"))
    }

    @Test
    fun `a few websites are offered, some that passed and some that were held back`() {
        val latest = (1..9).map { "ok$it.example.com." to false } + (1..5).map { "ad$it.example.com" to true }
        assertEquals(listOf("ok1.example.com", "ok2.example.com", "ok3.example.com", "ad1.example.com", "ad2.example.com"), Layers.pick(latest))
    }
}
