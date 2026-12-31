/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import com.celzero.bravedns.service.Layers
import com.celzero.bravedns.service.LeakTest
import com.celzero.bravedns.service.Places
import com.celzero.bravedns.service.PlainWords
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.service.TimedRules
import com.celzero.bravedns.service.UpdateWatch
import com.celzero.bravedns.service.WhyBlocked
import com.celzero.bravedns.service.WhyBlocked.Cause

/** Made-up data for the pictures and tests of the simple screens. */
internal object Samples {
    const val NOW = 1_790_000_000_000L
    val bank = RoadApp(10101, "com.example.bank", "My Bank")
    val tv = RoadApp(10102, "com.example.tv", "Television")
    val chat = RoadApp(10103, "com.example.chat", "Chat")
    val mail = RoadApp(10104, "com.example.mail", "Mail")
    val apps = listOf(chat, mail, bank, tv)

    val sweden = Road("wg1", "Sweden", Road.State.RUNS, takesRest = true, waits = true, apps = listOf(chat), sites = listOf("example.com"))
    val home = Road("wg2", "Home (Flint 2)", Road.State.DOWN, waits = true, apps = listOf(tv), sites = listOf("nas.example.net", "camera.example.net", "printer.example.net"))
    val spare = Road("wg3", "Spare", Road.State.OFF)
    val outside = Road(Roads.OUTSIDE, "", Road.State.RUNS, apps = listOf(bank))
    val map = RoadMap(true, listOf(sweden, home, spare, outside))

    private fun place(name: String, city: String, country: String, load: Int?, count: Int = 1) = com.celzero.bravedns.service.VpnServers.Place(city, country,
        listOf(com.celzero.bravedns.service.VpnServers.Server("$name.prod.surfshark.com", "k".repeat(43) + "=", name, load)), count)
    val serverPlaces = listOf(place("de-ber", "Berlin", "Germany", 31), place("de-fra", "Frankfurt am Main", "Germany", 24, 218),
        place("nl-ams", "Amsterdam", "Netherlands", 18, 4), place("us-bdn", "Bend", "United States", null))
    val simple = SimpleMode.State(map, SimpleMode.Blocking.BALANCED, SimpleMode.VpnFor.EVERYTHING, "wg1", true, false, 412, 3)

    /** the VPN that takes everything has dropped */
    val down = simple.copy(map = RoadMap(true, listOf(sweden.copy(state = Road.State.DOWN), home, outside)))

    private fun seen(app: RoadApp, target: String, lane: Road, why: WhyBlocked.Item? = null, times: Int = 1) =
        com.celzero.bravedns.service.LastSeen.Seen(app.uid, app.packageName, app.name, target, lane.id, lane.name, why, NOW, times)
    val activity by lazy {
        com.celzero.bravedns.ui.compose.statistics.ActivityState(412, listOf(4, 9, 3, 0, 0, 12, 30, 41, 38, 52, 47, 20).map { com.celzero.bravedns.ui.compose.statistics.Bar(it.toLong(), it * 4L) }, listOf(
            seen(chat, "chat.example.com", sweden, times = 4),
            seen(tv, "ads.example.com", outside, item("ads.example.com", Cause.LIST, "HaGeZi Pro:privacy")),
            seen(bank, "bank.example.com", outside),
            seen(tv, "video.example.com", home, item("video.example.com", Cause.VPN, "Rule #17")),
            seen(RoadApp(-1000, "", ""), "tracker.example.org", outside, item("tracker.example.org", Cause.LIST, ""))))
    }

    private fun item(target: String, cause: Cause, detail: String, times: Int = 1) = WhyBlocked.Item(target, true, cause, detail, times, NOW)

    val why = WhyState(
        loading = false,
        apps = listOf(
            WhyBlocked.AppItems(tv.uid, tv.packageName, tv.name, listOf(
                item("ads.example.com", Cause.LIST, "HaGeZi Pro:privacy", 12),
                item("video.example.com", Cause.VPN, "Rule #17", 3),
                item("login.example.com", Cause.RULE, "Rule #2E"),
                item("cdn.example.com", Cause.NETWORK, "Rule #18"))),
            WhyBlocked.AppItems(-1000, "", "", listOf(item("tracker.example.org", Cause.LIST, "")))
        ),
        timed = listOf(TimedRules.Timed("shop.example.com", chat.uid, NOW + 41 * 60_000L, null))
    )

    val layers = LayersState(listOf(tv, chat, bank), apps, listOf("video.example.com", "ads.example.com"),
        Layers.Way(chat, "video.example.com", null, Layers.Rule.NONE, Layers.Lists.CLEAR, "", listOf(sweden)))
    val layersStopped = layers.copy(way = Layers.Way(tv, "ads.example.com", null, Layers.Rule.NONE, Layers.Lists.LISTED, "HaGeZi Pro:privacy", listOf(sweden)))
    val layersWaits = layers.copy(way = Layers.Way(tv, null, null, Layers.Rule.NONE, Layers.Lists.ASKED, "", listOf(home)))

    val words = PlainWords.read("Chat through Sweden, my bank never, hello", apps, map)
    val days = listOf(
        com.celzero.bravedns.service.EarlierDays.Day("u5", NOW - 3_600_000L, true, "Everything goes through Sweden."),
        com.celzero.bravedns.service.EarlierDays.Day("d4", NOW - 86_400_000L, false, "Everything goes through Sweden. My Bank stays outside."),
        com.celzero.bravedns.service.EarlierDays.Day("d3", NOW - 3 * 86_400_000L, false, null)
    )
    val past get() = words.orders.withIndex().associate { (i, o) -> o to com.celzero.bravedns.service.Preview.Effect(214 * i, 3) }
    val updates = UpdateWatch.Report(listOf(UpdateWatch.News(chat, System.currentTimeMillis() - 3 * 86_400_000L, mapOf("TikTok" to listOf("api.tiktokv.com"), "Criteo" to listOf("criteo.com")))), 21)
    val places = Places.State(listOf(sweden, home), "wg1", true, listOf("Home Wi-Fi"))

    val leakTest = LeakTest.State.Done(listOf(
        LeakTest.Result(sweden, true, true, listOf(LeakTest.Check("Chat", false, LeakTest.Verdict.WAITS), LeakTest.Check("example.com", true, LeakTest.Verdict.WAITS))),
        LeakTest.Result(home, true, true, listOf(LeakTest.Check("Television", false, LeakTest.Verdict.WAITS)))
    ))
}
