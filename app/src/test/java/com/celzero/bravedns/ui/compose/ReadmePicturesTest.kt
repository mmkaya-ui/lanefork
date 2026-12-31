/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.service.BlocklistCatalog
import com.celzero.bravedns.service.Blocklists
import com.celzero.bravedns.service.Culprit
import com.celzero.bravedns.service.CulpritSearch
import com.celzero.bravedns.service.EarlierDays
import com.celzero.bravedns.service.GuestShare
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.service.Layers
import com.celzero.bravedns.service.LeakTest
import com.celzero.bravedns.service.PlainWords
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.service.TimedRules
import com.celzero.bravedns.service.WhyBlocked
import com.celzero.bravedns.service.WhyBlocked.Cause
import com.celzero.bravedns.ui.compose.dns.BlocklistActions
import com.celzero.bravedns.ui.compose.dns.BlocklistsContent
import com.celzero.bravedns.ui.compose.dns.HomeDnsContent
import com.celzero.bravedns.ui.compose.dns.HomeDnsTest
import com.celzero.bravedns.ui.compose.lines.AppLane
import com.celzero.bravedns.ui.compose.lines.LanePicker
import com.celzero.bravedns.ui.compose.lines.RouteMapContent
import com.celzero.bravedns.ui.compose.rules.AddressRoutePicker
import com.celzero.bravedns.ui.compose.rules.RouteTunnel
import com.celzero.bravedns.ui.compose.simple.EarlierContent
import com.celzero.bravedns.ui.compose.simple.LayersContent
import com.celzero.bravedns.ui.compose.simple.LayersState
import com.celzero.bravedns.ui.compose.simple.LeakTestContent
import com.celzero.bravedns.ui.compose.simple.MoreContent
import com.celzero.bravedns.ui.compose.simple.MoveInContent
import com.celzero.bravedns.ui.compose.simple.SimpleHomeContent
import com.celzero.bravedns.ui.compose.simple.WhyContent
import com.celzero.bravedns.ui.compose.simple.WhyState
import com.celzero.bravedns.ui.compose.wireguard.GuestShareContent
import com.celzero.bravedns.ui.compose.wireguard.VpnProviderContent
import com.celzero.bravedns.util.Themes
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the screens that docs/ shows, with made-up data. scripts/readme_pictures.py puts them there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w380dp-h780dp-xxhdpi")
class ReadmePicturesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val chat = RoadApp(10101, "org.example.chat", "Chat")
    private val tv = RoadApp(10102, "org.example.tv", "TV")
    private val bank = RoadApp(10103, "org.example.bank", "My Bank")
    private val mail = RoadApp(10104, "org.example.mail", "Mail")
    private val sweden = Road("wg1", "Sweden", Road.State.RUNS, takesRest = true, waits = true, apps = listOf(tv), sites = listOf("example.com"))
    private val house = Road("wg2", "Home (Flint 2)", Road.State.RUNS, waits = true, apps = listOf(chat), sites = listOf("nas.example.net"))
    private val outside = Road(Roads.OUTSIDE, "", Road.State.RUNS, apps = listOf(bank))
    private val map = RoadMap(true, listOf(sweden, house, outside))

    // no real app is installed here, so each gets a coloured letter
    private fun icons() = listOf(chat to 0xFF2E7D32, tv to 0xFFC62828, bank to 0xFF1565C0, mail to 0xFFEF6C00).forEach { (app, color) ->
        val b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toInt(); textSize = 84f; textAlign = android.graphics.Paint.Align.CENTER }
        android.graphics.Canvas(b).apply {
            drawRoundRect(0f, 0f, 144f, 144f, 40f, 40f, paint)
            drawText(app.name.take(1), 72f, 102f, paint.apply { this.color = android.graphics.Color.WHITE })
        }
        shadowOf(compose.activity.packageManager).setApplicationIcon(app.packageName, BitmapDrawable(compose.activity.resources, b))
    }

    private fun picture(name: String, before: () -> Unit = {}, content: @Composable () -> Unit) {
        icons()
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        compose.setContent {
            RethinkTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() } }
        }
        compose.waitForIdle()
        // icons are loaded on another thread
        Thread.sleep(500)
        compose.waitForIdle()
        before()
        val dir = File("build/reports/screens").apply { mkdirs() }
        File(dir, "readme-$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun address() = picture("address") {
        Column(Modifier.padding(16.dp)) {
            Text("*.example.org", style = MaterialTheme.typography.headlineSmall)
            Text("All apps", Modifier.padding(top = 4.dp, bottom = 16.dp))
            val vpns = listOf(RouteTunnel("wg1", "Home (Flint 2)", true), RouteTunnel("wg2", "Provider, Sweden", true), RouteTunnel("wg3", "Provider, Japan", true))
            AddressRoutePicker("wg1", vpns, sharedIpHint = true) {}
        }
    }

    @Test
    fun blocklists() {
        // the edition for Google Play has no lists against ads
        org.junit.Assume.assumeTrue(com.celzero.bravedns.BuildConfig.AD_BLOCKING)
        val state = Blocklists.State(
            listOf(Blocklists.Choice(BlocklistCatalog.RECOMMENDED, optimized = true), Blocklists.Choice("hz_tifmini")),
            mapOf(
                BlocklistCatalog.RECOMMENDED to Blocklists.ListState(240_229, 25_668, System.currentTimeMillis()),
                "hz_tifmini" to Blocklists.ListState(131_402, 131_402, System.currentTimeMillis())
            )
        )
        picture("blocklists", { compose.onNodeWithTag("bl_group_ADS").performClick(); compose.waitForIdle() }) {
            BlocklistsContent(state, 7, mockk<BlocklistActions>(relaxed = true))
        }
    }

    @Test
    fun home() = picture("home") {
        HomeDnsContent(HomeDns.Settings(true, "192.168.8.1:53", emptyList(), 3, false), "192.168.8.1", listOf(3 to "Home (Flint 2)"), HomeDnsTest.Answered(12), true, {}, {}, {})
    }

    @Test
    fun share() = picture("share") {
        val session = GuestShare.Session("wg1", "Provider, Sweden", "AndroidShare_4821", "k7wq2mzp", "192.168.49.1", 41234, 41235, "abc234", "k7wq2mzpxy34")
        GuestShareContent(GuestShare.State.On(session), emptyList(), {}, {})
    }

    @Test
    fun simple() = picture("simple") {
        val state = SimpleMode.State(map, SimpleMode.Blocking.BALANCED, SimpleMode.VpnFor.EVERYTHING, "wg1", true, false, 412, 0)
        SimpleHomeContent(state, true, listOf(chat, tv, bank, mail), emptyList(), "192.168.8.1", mockk(relaxed = true))
    }

    @Test
    fun down() = picture("down") {
        val broken = RoadMap(true, listOf(sweden, house.copy(state = Road.State.DOWN), outside))
        SimpleHomeContent(SimpleMode.State(broken, SimpleMode.Blocking.BALANCED, SimpleMode.VpnFor.EVERYTHING, "wg1", true, false, 412, 0), true, listOf(chat, tv, bank, mail), emptyList(), "192.168.8.1", mockk(relaxed = true))
    }

    @Test
    fun app() = picture("app") {
        Column(Modifier.padding(16.dp)) {
            Text("TV", style = MaterialTheme.typography.headlineSmall)
            Text("Which line should it take?", Modifier.padding(top = 4.dp, bottom = 16.dp))
            LanePicker(AppLane(RoadMap(true, listOf(sweden, house, Road("wg3", "Japan", Road.State.OFF, waits = true), outside)), "wg1")) {}
        }
    }

    @Test
    fun lines() = picture("lines") { RouteMapContent(map, listOf(chat, tv, bank, mail), mockk(relaxed = true)) }

    @Test
    fun why() = picture("why") {
        fun item(target: String, cause: Cause, detail: String, times: Int) = WhyBlocked.Item(target, true, cause, detail, times, NOW)
        val state = WhyState(loading = false, apps = listOf(WhyBlocked.AppItems(tv.uid, tv.packageName, tv.name, listOf(
            item("events.appsflyer.com", Cause.LIST, "HaGeZi Pro:privacy", 12), item("video.example.com", Cause.VPN, "Rule #17", 3)))),
            timed = listOf(TimedRules.Timed("shop.example.com", chat.uid, NOW + 41 * 60_000L, null)))
        WhyContent(state, NOW, mockk(relaxed = true))
    }

    @Test
    fun leaks() = picture("leaks") {
        fun ok(name: String, isSite: Boolean = false) = LeakTest.Check(name, isSite, LeakTest.Verdict.WAITS)
        LeakTestContent(LeakTest.State.Done(listOf(
            LeakTest.Result(sweden, true, true, listOf(ok("TV"), ok("example.com", true))),
            LeakTest.Result(house, true, true, listOf(ok("Chat"), ok("nas.example.net", true))))), map.vpns, true, true, {}, {})
    }

    @Test
    fun words() = picture("words", { compose.onNodeWithTag("more_text").performTextInput(SAID); compose.waitForIdle() }) {
        val said = PlainWords.read(SAID, listOf(chat, tv, bank, mail), map)
        MoreContent(said, false, map, true, {}, {}, {}, said.orders.withIndex().associate { (i, o) -> o to com.celzero.bravedns.service.Preview.Effect(214 / (i * 4 + 1), 1) }) {}
    }

    @Test
    fun layers() = picture("layers") {
        val way = Layers.Way(tv, "video.example.com", null, Layers.Rule.NONE, Layers.Lists.CLEAR, "", listOf(sweden))
        LayersContent(LayersState(listOf(tv, chat, bank), listOf(chat, tv, bank, mail), listOf("video.example.com", "ads.example.com"), way), mockk(relaxed = true))
    }

    @Test
    fun find() = picture("find") {
        val names = listOf("events.example.com", "login.example.com", "cdn.example.com", "metrics.example.com", "ads.example.com", "push.example.com")
        val app = WhyBlocked.AppItems(tv.uid, tv.packageName, tv.name, names.map { WhyBlocked.Item(it, true, Cause.LIST, "HaGeZi Pro:privacy", 2, NOW) })
        WhyContent(WhyState(loading = false, apps = listOf(app), find = Culprit.Running(app, CulpritSearch(names).answer(true), NOW)), NOW, mockk(relaxed = true))
    }

    @Test
    fun days() {
        val now = System.currentTimeMillis()
        val said = listOf("Everything goes through Sweden. My Bank stays outside.", "Everything goes through Sweden. My Bank stays outside.", "Everything goes through Sweden.", "Only TV goes through Sweden.")
        picture("days") { EarlierContent(said.mapIndexed { i, s -> EarlierDays.Day("d$i", now - (i + 1) * DAY, false, s) }, EarlierDays.State(), true, mockk(relaxed = true)) }
    }

    @Test
    fun move() = picture("move") { MoveInContent(true, mockk(relaxed = true)) }

    @Test
    fun services() = picture("services") { VpnProviderContent(null, {}, {}, {}, {}, {}) }

    private companion object {
        const val SAID = "TV through Sweden, my bank never"
        const val DAY = 86_400_000L
        const val NOW = 1_800_000_000_000L
    }
}
