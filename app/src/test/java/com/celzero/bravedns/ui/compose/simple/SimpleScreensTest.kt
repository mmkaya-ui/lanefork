/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.compose.ui.test.assertTextContains
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.service.CulpritSearch
import com.celzero.bravedns.service.Culprit
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.celzero.bravedns.service.LeakTest
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.service.SimpleMode.Blocking
import com.celzero.bravedns.service.SimpleMode.VpnFor
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.lines.RoadActions
import com.celzero.bravedns.ui.compose.lines.RouteMapContent
import com.celzero.bravedns.util.Themes
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w400dp-h2600dp-xhdpi")
class SimpleScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val simple = mockk<SimpleActions>(relaxed = true)
    private val roads = mockk<RoadActions>(relaxed = true)
    private val why = mockk<WhyActions>(relaxed = true)

    @Before fun theme() = compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))

    private fun home(state: SimpleMode.State, router: String? = null) = compose.setContent {
        RethinkTheme { SimpleHomeContent(state, true, Samples.apps, listOf(Samples.bank, Samples.tv), router, simple) }
    }

    private fun tap(tag: String) = compose.onNodeWithTag(tag).performClick()

    @Test
    fun `the home screen says in one sentence where everything goes`() {
        val r = compose.activity.resources
        fun said(m: RoadMap) = sentenceOf(r, m).joinToString("") { it.text }
        assertEquals("Everything goes through Sweden. Television, nas.example.net and 2 more wait until Home (Flint 2) is back. My Bank stays outside.", said(Samples.map))
        val sweden = Samples.sweden.copy(apps = emptyList(), sites = emptyList())
        val home = Samples.home.copy(sites = emptyList())
        val out = Samples.outside
        assertEquals("Everything goes through Sweden, Television waits until Home (Flint 2) is back and My Bank stays outside.", said(RoadMap(true, listOf(sweden, home, out))))
        assertEquals("Everything goes through Sweden.", said(RoadMap(true, listOf(sweden, out.copy(apps = emptyList())))))
        assertEquals("Television goes outside while Home (Flint 2) is down and everything else goes straight to the internet.", said(RoadMap(true, listOf(home.copy(waits = false), out.copy(takesRest = true)))))
        assertEquals("Everything goes straight to the internet.", said(RoadMap(true, listOf(out.copy(takesRest = true)))))
    }

    @Test
    fun `the lines on top show what goes where, and a pause is one tap away`() {
        compose.setContent { RethinkTheme { SimpleHomeContent(Samples.simple, true, Samples.apps, emptyList(), null, simple) } }
        compose.onNodeWithTag("station_wg1").assertTextContains("Sweden", substring = true)
        compose.onNodeWithTag("station_wg2").assertTextContains("No connection, waiting", substring = true)
        // switched off and without a job
        compose.onNodeWithTag("station_wg3").assertDoesNotExist()
        compose.onNodeWithTag("station_direct").assertTextContains("My Bank", substring = true)
        tap("station_wg1")
        tap("pause")
        tap("pause_choose")
        tap("pause_60")
        verify { simple.openMap(); simple.pause(15); simple.pause(60) }
    }

    @Test
    fun `an app takes the line that is tapped`() {
        val chosen = mutableListOf<String>()
        compose.setContent { RethinkTheme { com.celzero.bravedns.ui.compose.lines.LanePicker(com.celzero.bravedns.ui.compose.lines.AppLane(Samples.map, "wg1")) { chosen += it } } }
        compose.onNodeWithTag("lane_wg1").assertIsSelected()
        listOf("lane_rest", "lane_wg2", "lane_${Roads.OUTSIDE}", "lane_none").forEach { tap(it) }
        assertEquals(listOf("rest", "wg2", Roads.OUTSIDE, "none"), chosen)
    }

    @Test
    fun `the same connection again is one row, and the newest comes first`() {
        fun seen(target: String, at: Long, blocked: Boolean = false) = com.celzero.bravedns.service.LastSeen.Seen(1, "a", "A", target, Roads.OUTSIDE, "",
            if (blocked) com.celzero.bravedns.service.WhyBlocked.Item(target, true, com.celzero.bravedns.service.WhyBlocked.Cause.APP, "", 1, at) else null, at)
        val rows = com.celzero.bravedns.service.LastSeen.pick(listOf(seen("x", 1), seen("y", 2), seen("x", 5), seen("x", 3, blocked = true)))
        assertEquals(listOf(Triple("x", 5L, 2), Triple("x", 3L, 1), Triple("y", 2L, 1)), rows.map { Triple(it.target, it.at, it.times) })
    }

    @Test
    fun `an order in plain words says what it would have changed`() {
        val o = Samples.words.orders.first()
        compose.setContent { RethinkTheme { MoreContent(Samples.words, false, Samples.map, false, {}, {}, {}, mapOf(o to com.celzero.bravedns.service.Preview.Effect(214, 3))) {} } }
        compose.onNodeWithTag("words_past").assertExists().assertTextContains("214", substring = true)
    }

    @Test
    fun `going back to an earlier day is asked once more, and not while it is busy`() {
        val act = mockk<EarlierActions>(relaxed = true)
        var state by mutableStateOf(com.celzero.bravedns.service.EarlierDays.State(com.celzero.bravedns.service.EarlierDays.Now.SAVING))
        compose.setContent { RethinkTheme { EarlierContent(Samples.days, state, true, act) } }
        tap("day_d4")
        compose.onNodeWithTag("days_go").assertDoesNotExist()
        state = com.celzero.bravedns.service.EarlierDays.State()
        compose.waitForIdle()
        tap("day_d4")
        verify(exactly = 0) { act.goBack(any()) }
        compose.onNodeWithTag("days_go").performClick()
        tap("days_save")
        tap("days_keep")
        verify(exactly = 1) { act.goBack("d4"); act.saveNow(); act.keep(false) }
    }

    @Test
    fun `the layer view shows where it ends, also when the vpn fails`() {
        val act = mockk<LayersActions>(relaxed = true)
        var state by mutableStateOf(Samples.layers)
        compose.setContent { RethinkTheme { LayersContent(state, act) } }
        compose.onNodeWithTag("way_head").assertTextEquals("Chat goes through Sweden")
        compose.onNodeWithTag("way_broken").performScrollTo().performClick()
        compose.onNodeWithTag("way_head").assertTextEquals("Chat waits. Nothing gets out")
        state = Samples.layersStopped
        compose.waitForIdle()
        compose.onNodeWithTag("way_head").assertTextEquals("Stopped by your blocklists")
        compose.onNodeWithTag("way_broken").assertDoesNotExist()
        compose.onNodeWithTag("layer_LISTS").performScrollTo().performClick()
        compose.onNodeWithTag("way_app_${Samples.bank.uid}").performScrollTo().performClick()
        compose.onNodeWithTag("way_site_video.example.com").performScrollTo().performClick()
        verify { act.change(com.celzero.bravedns.service.Layers.Step.LISTS); act.pick(Samples.bank); act.ask("video.example.com") }
    }

    @Test
    fun `who has Rethink is offered to take over, once`() {
        val move = mockk<MoveInActions>(relaxed = true)
        var offered by mutableStateOf(true)
        var steps by mutableStateOf(false)
        compose.setContent {
            RethinkTheme {
                if (steps) MoveInContent(true, move)
                else SimpleHomeContent(Samples.simple, true, Samples.apps, emptyList(), null, simple, offered)
            }
        }
        tap("move_yes")
        tap("move_no")
        verify { simple.moveIn(true); simple.moveIn(false) }
        offered = false
        compose.waitForIdle()
        compose.onNodeWithTag("move_card").assertDoesNotExist()
        steps = true
        compose.waitForIdle()
        compose.onNodeWithTag("move_open").performScrollTo().performClick()
        compose.onNodeWithTag("move_file").performScrollTo().performClick()
        verify { move.openRethink(); move.chooseFile() }
    }

    @Test
    fun `a newer version can be looked at or put off, and the search for it turned off`() {
        var newer by mutableStateOf<String?>("99.1")
        val turned = mutableListOf<Boolean>()
        var more by mutableStateOf(false)
        compose.setContent {
            RethinkTheme {
                if (more) MoreContent(null, false, Samples.map, false, {}, {}, {}, versions = true, onVersions = { turned += it }) {}
                else SimpleHomeContent(Samples.simple, true, Samples.apps, emptyList(), null, simple, newer = newer)
            }
        }
        tap("version_yes")
        tap("version_no")
        verify { simple.newVersion(true); simple.newVersion(false) }
        newer = null
        compose.waitForIdle()
        compose.onNodeWithTag("version_card").assertDoesNotExist()
        more = true
        compose.waitForIdle()
        compose.onNodeWithTag("versions").performScrollTo().performClick()
        assertEquals(listOf(false), turned)
    }

    @Test
    fun `a level of blocking is one tap away and the current one is marked`() {
        home(Samples.simple)
        tap("choice_blocking")
        compose.onNodeWithTag("block_BALANCED").assertIsSelected()
        tap("block_STRICT")
        verify { simple.setBlocking(Blocking.STRICT) }
    }

    // a text field inside a dialog never comes to rest in Robolectric, so what is in it is tested by itself
    @Test
    fun `apps can be searched and ticked, and only the changes are sent`() {
        val had = setOf(Samples.chat.uid)
        var chosen by mutableStateOf(had)
        compose.setContent { RethinkTheme { AppList(Samples.apps, had, chosen) { chosen = it } } }
        compose.onNodeWithTag("picker_${Samples.chat.uid}").assertIsOn()
        tap("picker_${Samples.chat.uid}")
        compose.onNodeWithTag("picker_search").performTextInput("mai")
        compose.onNodeWithTag("picker_${Samples.tv.uid}").assertDoesNotExist()
        tap("picker_${Samples.mail.uid}")
        assertEquals(setOf(Samples.mail.uid), chosen)
        val sent = mutableListOf<Pair<Set<Int>, String?>>()
        sendChanges(had, chosen, "wg1") { uids, road -> sent += uids to road }
        assertEquals(listOf(setOf(Samples.mail.uid) to "wg1", had to null), sent)
        sendChanges(had, had, "wg1") { _, _ -> error("nothing changed") }
    }

    @Test
    fun `suggestions leave out what is outside already`() {
        home(Samples.simple)
        tap("choice_outside")
        compose.onNodeWithTag("offer_${Samples.bank.uid}").assertDoesNotExist()
        tap("offer_${Samples.tv.uid}")
        verify { simple.moveApps(setOf(Samples.tv.uid), Roads.OUTSIDE) }
        tap("out_${Samples.bank.uid}")
        verify { simple.moveApps(setOf(Samples.bank.uid), null) }
    }

    @Test
    fun `the router is only asked about when there is one, the drop only with a vpn`() {
        home(SimpleMode.State())
        compose.onNodeWithTag("choice_router").assertDoesNotExist()
        compose.onNodeWithTag("choice_drop").assertDoesNotExist()
        compose.onNodeWithTag("extras").assertDoesNotExist()
        tap("choice_vpn")
        tap("add_vpn")
        verify { simple.addVpn() }
    }

    @Test
    fun `router and drop choices reach their settings`() {
        home(Samples.simple, "192.168.8.1")
        tap("choice_router")
        tap("router_yes")
        verify { simple.setRouterFilter(true) }
        tap("choice_drop")
        tap("drop_go")
        verify { simple.setStopOnDrop(false) }
        tap("extras")
        tap("why")
        verify { simple.openAdvanced(); simple.openWhy() }
    }

    @Test
    fun `the status says only what is known`() {
        val r = compose.activity.resources
        val s = Samples.simple
        // the edition for Google Play has no lists against ads
        val (what, open) = if (BuildConfig.AD_BLOCKING) "ads and trackers" to "Ads and trackers" else "lookups" to "Dangerous sites"
        assertEquals("412 $what blocked today. Everything goes through Sweden, with 1 exception.", statusOf(r, s, true).body)
        assertEquals("Everything goes through Sweden, with 1 exception.", statusOf(r, s.copy(blockedToday = null), true).body)
        assertTrue(statusOf(r, s.copy(blocking = Blocking.OFF), true).body.startsWith("$open are not blocked."))
        assertEquals("Off", statusOf(r, s, false).head)
        val down = s.copy(map = RoadMap(true, listOf(Samples.sweden.copy(state = Road.State.DOWN), Samples.outside)))
        assertTrue(statusOf(r, down, true).alarm)
        assertEquals("Sweden is down", statusOf(r, down, true).head)
        assertEquals("On", statusOf(r, s.copy(blocking = Blocking.OFF, vpnFor = VpnFor.NOTHING), true).head)
        // a vpn that is not in use is no news
        assertFalse(statusOf(r, down.copy(vpnFor = VpnFor.NOTHING), true).alarm)
    }

    @Test
    fun `an app and a website move to another line`() {
        every { roads.moveSite(any(), any()) } returns true
        compose.setContent { RethinkTheme { RouteMapContent(Samples.map, Samples.apps, roads) } }
        tap("app_${Samples.chat.uid}")
        compose.onNodeWithTag("move_wg1").assertIsSelected()
        tap("move_wg2")
        verify { roads.moveApps(setOf(Samples.chat.uid), "wg2") }
        tap("site_example.com")
        tap("move_rest")
        verify { roads.moveSite("example.com", null) }
        tap("rest")
        tap("move_direct")
        verify { roads.moveRest(Roads.OUTSIDE) }
        // the place it is at already is no move
        tap("app_${Samples.bank.uid}")
        tap("move_direct")
        verify(exactly = 0) { roads.moveApps(setOf(Samples.bank.uid), any()) }
    }

    @Test
    fun `what was held back can be let through, but not what merely failed`() {
        compose.setContent { RethinkTheme { WhyContent(Samples.why, Samples.NOW, why) } }
        val app = Samples.why.apps.first()
        tap("hour_ads.example.com")
        verify { why.allow(app, app.items[0], true) }
        tap("always_login.example.com")
        verify { why.allow(app, app.items[2], false) }
        compose.onNodeWithTag("hour_video.example.com").assertDoesNotExist()
        compose.onNodeWithTag("always_video.example.com").assertExists()
        compose.onNodeWithTag("always_cdn.example.com").assertDoesNotExist()
        compose.onNodeWithText("Allowed for 41 more minutes").assertExists()
        compose.onNodeWithText("On a blocklist: HaGeZi Pro. 12 times.").assertExists()
        tap("end_shop.example.com")
        verify { why.end(Samples.why.timed.first()) }
    }

    @Test
    fun `a move can be taken back`() {
        compose.setContent { RethinkTheme { RouteMapContent(Samples.map, Samples.apps, roads) } }
        tap("app_${Samples.chat.uid}")
        tap("move_direct")
        compose.onNodeWithText("Chat now goes: Outside the VPN").assertExists()
        compose.onNodeWithText("Undo").performClick()
        verifyOrder {
            roads.moveApps(setOf(Samples.chat.uid), Roads.OUTSIDE)
            roads.moveApps(setOf(Samples.chat.uid), "wg1")
        }
    }

    @Test
    fun `the search asks one question at a time and ends with what was found`() {
        val app = Samples.why.apps.first()
        var state by mutableStateOf(Samples.why.copy(findable = setOf(app.uid)))
        compose.setContent { RethinkTheme { WhyContent(state, Samples.NOW, why) } }
        tap("find_${app.uid}")
        verify { why.find(app) }
        fun show(s: CulpritSearch) { state = state.copy(find = Culprit.Running(app, s, 0L)); compose.waitForIdle() }
        val search = CulpritSearch(listOf("ads.example.com", "login.example.com"))
        show(search)
        compose.onNodeWithTag("hour_ads.example.com").assertDoesNotExist()
        compose.onNodeWithText("About 3 more answers").assertExists()
        tap("find_works")
        verify { why.answer(true) }
        show(search.answer(true).answer(false).answer(true))
        compose.onNodeWithTag("found_login.example.com").assertExists()
        compose.onNodeWithTag("find_works").assertDoesNotExist()
        tap("find_keep")
        verify { why.keepFound() }
        show(search.answer(false))
        tap("find_stop")
        verify { why.stopFind() }
    }

    @Test
    fun `an address can be copied or sent down another line`() {
        compose.setContent { RethinkTheme { WhyContent(Samples.why, Samples.NOW, why) } }
        compose.onNodeWithTag("target_ads.example.com").performTouchInput { longClick() }
        tap("copy_ads.example.com")
        tap("target_ads.example.com")
        tap("line_ads.example.com")
        verify { why.copy("ads.example.com"); why.chooseLine("ads.example.com") }
    }

    @Test
    fun `places are switched on with their names, and a change counts at once`() {
        val act = mockk<PlacesActions>(relaxed = true)
        compose.setContent { RethinkTheme { PlacesContent(Samples.places, "Cafe", true, act) } }
        tap("place_current")
        verify { act.turn(true, "wg1", listOf("Home Wi-Fi", "Cafe")) }
        tap("places_off")
        verify { act.turn(false, "wg1", any()) }
        compose.onNodeWithTag("places_location").assertDoesNotExist()
    }

    @Test
    fun `a pack changes nothing before a line is chosen`() {
        val act = mockk<PacksActions>(relaxed = true)
        compose.setContent { RethinkTheme { PacksContent(Samples.map, null, null, emptyMap(), null, false, emptySet(), act) } }
        tap("pack_Netflix")
        verify(exactly = 0) { act.apply(any(), any()) }
        tap("pack_on_wg1")
        verify { act.apply(match { "netflix.com" in it.sites }, "wg1") }
    }

    @Test
    fun `a leak is never shown as passed`() {
        val leaks = LeakTest.Result(Samples.home, true, true, listOf(LeakTest.Check("Television", false, LeakTest.Verdict.LEAKS)))
        val state = LeakTest.State.Done(Samples.leakTest.results.take(1) + leaks)
        compose.setContent { RethinkTheme { LeakTestContent(state, Samples.map.vpns, true, true, {}, {}) } }
        compose.onNodeWithTag("prove_result").assertTextEquals("1 of 2 VPNs passed.")
        compose.onNodeWithText("Would leak").assertExists()
        compose.onNodeWithTag("prove_android").assertDoesNotExist()
    }
}
