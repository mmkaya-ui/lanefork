/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.R
import com.celzero.bravedns.service.PlainWords.Order
import com.celzero.bravedns.service.PlainWords.Verb
import com.celzero.bravedns.service.PlainWords.What
import com.celzero.bravedns.ui.compose.simple.Place
import com.celzero.bravedns.ui.compose.simple.Samples
import com.celzero.bravedns.ui.compose.simple.find
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WordsAndPacksTest {
    private val apps = Samples.apps + RoadApp(10110, "com.netflix.mediaclient", "Netflix")
    private val netflix = What.App(apps.last())

    private fun read(text: String) = PlainWords.read(text, apps, Samples.map)

    @Test
    fun `the sentence from the plan works`() {
        val r = read("Netflix through Sweden, my bank never")
        assertEquals(listOf(Order(Verb.SEND, netflix, "wg1"), Order(Verb.SEND, What.App(Samples.bank), Roads.OUTSIDE)), r.orders)
        assertEquals(emptyList<String>(), r.unclear)
    }

    @Test
    fun `it reads turkish, endings and names in brackets`() {
        val r = PlainWords.read("Netflix İsveç’ten gitsin, television vpn dışında", apps, RoadMap(true, listOf(Samples.sweden.copy(name = "İsveç"), Samples.outside)))
        assertEquals(listOf(Order(Verb.SEND, netflix, "wg1"), Order(Verb.SEND, What.App(Samples.tv), Roads.OUTSIDE)), r.orders)
        assertEquals("wg2", read("send chat over home (flint 2)").orders.single().road)
    }

    @Test
    fun `websites, several at once, and block or allow`() {
        assertEquals(What.Site(listOf("example.com"), "example.com"), read("www.example.com via Sweden").orders.single().what)
        assertEquals(listOf(Samples.chat, Samples.mail), read("chat and mail through sweden").orders.map { (it.what as What.App).app })
        assertEquals(Verb.BLOCK, read("block tiktok").orders.single().verb)
        assertTrue((read("block tiktok").orders.single().what as What.Site).names.contains("tiktokcdn.com"))
        assertEquals(Verb.ALLOW, read("unblock chat").orders.single().verb)
        assertNull(read("mail with everything else").orders.single().road)
    }

    @Test
    fun `short names need the whole name`() {
        val tv = RoadApp(10120, "org.example.tv", "TV")
        assertEquals(listOf(Order(Verb.SEND, What.App(tv), "wg1")), PlainWords.read("TV through Sweden", apps + tv, Samples.map).orders)
        assertEquals("X (Twitter)", (PlainWords.read("x through Sweden", apps, Samples.map).orders.single().what as What.Site).label)
        assertEquals(emptyList<Order>(), read("ch through Sweden").orders)
        // the opposite of what was asked would be worse than nothing
        assertEquals(emptyList<Order>(), read("chat never through Sweden").orders)
        assertEquals(emptyList<Order>(), read("do not block chat").orders)
    }

    @Test
    fun `what is not clear is not guessed`() {
        // one of two is unknown, so nothing is done with the other either
        val r = read("chat and wobble through Sweden, hello there")
        assertEquals(emptyList<Order>(), r.orders)
        assertEquals(2, r.unclear.size)
        val twoBanks = apps + RoadApp(10111, "com.other.bank", "Bank of Elsewhere")
        assertEquals(emptyList<Order>(), PlainWords.read("bank outside", twoBanks, Samples.map).orders)
        assertEquals(emptyList<Order>(), read("Sweden").orders)
        assertEquals(emptyList<Order>(), read("").orders)
    }

    @Test
    fun `a name leads to its owner, and others to what was registered`() {
        assertEquals("Netflix", SiteNames.ownerOf("ipv4-c001-ist001.1.oca.nflxvideo.net"))
        assertEquals("Google Ads", SiteNames.companyOf("ad.doubleclick.net"))
        assertEquals("AppsFlyer", SiteNames.companyOf("events.appsflyer.com"))
        assertNull(SiteNames.ownerOf("notnetflix.com"))
        assertEquals("example.co.uk", SiteNames.companyOf("a.b.example.co.uk"))
        assertEquals("example.org", SiteNames.companyOf("a.b.example.org"))
        assertEquals("localhost", SiteNames.companyOf("localhost"))
    }

    @Test
    fun `an update is news only for companies that were not there before`() {
        val before = listOf("a.example.com", "b.example.com", "x.netflix.com", "c.example.com", "d.example.com")
        assertEquals(mapOf("TikTok" to listOf("api.tiktokv.com")), UpdateWatch.compare(before, listOf("z.example.com", "nflxvideo.net", "api.tiktokv.com")))
        // too little is known about the time before
        assertEquals(emptyMap<String, List<String>>(), UpdateWatch.compare(listOf("a.example.com"), listOf("api.tiktokv.com")))
    }

    @Test
    fun `a pack survives the trip and holds nothing of a vpn`() {
        val pack = RulePacks.from(Samples.map, "Mine")
        val text = RulePacks.write(pack)
        assertEquals(pack, RulePacks.read(text))
        assertEquals(listOf("Sweden", "Home (Flint 2)", null), pack.groups.map { it.line })
        listOf("wg1", "key", "endpoint").forEach { assertFalse(it, text.contains(it, ignoreCase = true)) }
    }

    @Test
    fun `a pack from a stranger is cleaned or refused`() {
        listOf("", "hello", "lanefork-pack:", "lanefork-pack:{}", """lanefork-pack:{"v":9,"groups":[]}""").forEach { assertNull(it, RulePacks.read(it)) }
        val odd = RulePacks.read("""lanefork-pack:{"v":1,"name":"x","groups":[{"apps":["com.ok","a b;c"],"sites":["https://www.ok.com/x","no name"]}]}""")!!
        assertEquals(RulePacks.Group(null, listOf("com.ok"), listOf("ok.com")), odd.groups.single())
        RulePacks.READY.forEach { (name, sites) -> assertTrue(name, sites.isNotEmpty()) }
    }

    @Test
    fun `settings are found by what they do`() {
        val c = ApplicationProvider.getApplicationContext<Application>()
        fun search(q: String) = find(q) { c.getString(it.title) + " " + c.getString(it.words) }
        assertTrue(Place.NETWORK in search("battery"))
        assertTrue(Place.GUESTS in search("hotspot"))
        assertEquals(listOf(Place.LOOK), search("dark"))
        assertEquals(emptyList<Place>(), search("xylophone"))
        assertEquals(emptyList<Place>(), search(" "))
    }

    @Test
    fun `the widget shows the status and the vpns in use`() {
        val c = ApplicationProvider.getApplicationContext<Application>()
        val v = StatusWidget.views(c, Samples.simple).apply(c, FrameLayout(c))
        assertEquals("Protected", v.findViewById<TextView>(R.id.widget_head).text.toString())
        assertEquals("● Sweden  Runs", v.findViewById<TextView>(R.id.widget_line1).text.toString())
        assertEquals("● Home (Flint 2)  Down. Its traffic waits.", v.findViewById<TextView>(R.id.widget_line2).text.toString())
        // the spare one is off
        assertEquals(View.GONE, v.findViewById<TextView>(R.id.widget_line3).visibility)
    }
}
