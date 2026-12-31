/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import com.celzero.bravedns.ui.compose.lines.AppLane
import com.celzero.bravedns.ui.compose.lines.Lane
import com.celzero.bravedns.ui.compose.lines.LanePicker
import com.celzero.bravedns.ui.compose.statistics.ActivityContent
import com.celzero.bravedns.ui.compose.statistics.ActivityState
import com.celzero.bravedns.ui.compose.home.HomeTourAnchors
import com.celzero.bravedns.ui.compose.chrome.HomeChromeLayout
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.size
import com.celzero.bravedns.R
import com.celzero.bravedns.service.EarlierDays
import com.celzero.bravedns.ui.compose.simple.LayersContent
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.core.graphics.ColorUtils
import com.celzero.bravedns.service.BlocklistCatalog
import com.celzero.bravedns.service.Blocklists
import com.celzero.bravedns.service.GuestShare
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.service.LeakTest
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.RouteWatch
import com.celzero.bravedns.service.RulePacks
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.ui.compose.about.*
import com.celzero.bravedns.ui.compose.dns.*
import com.celzero.bravedns.ui.compose.dnssettings.*
import com.celzero.bravedns.ui.compose.home.OFF_ALPHA
import com.celzero.bravedns.ui.compose.lines.RouteMapContent
import com.celzero.bravedns.ui.compose.networksettings.*
import com.celzero.bravedns.ui.compose.networksheets.*
import com.celzero.bravedns.ui.compose.rules.*
import com.celzero.bravedns.ui.compose.settings.*
import com.celzero.bravedns.ui.compose.simple.*
import com.celzero.bravedns.ui.compose.utilities.*
import com.celzero.bravedns.ui.compose.wireguard.*
import com.celzero.bravedns.util.Themes
import io.mockk.mockk
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every screen that can be drawn on its own, on a small phone with large text: no broken words, no empty placeholders, and text that can be read in every theme. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AllScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun screens(c: Context): Map<String, @Composable () -> Unit> {
        val lists = Blocklists.State(
            listOf(Blocklists.Choice(BlocklistCatalog.RECOMMENDED, optimized = true)),
            mapOf(BlocklistCatalog.RECOMMENDED to Blocklists.ListState(240_229, 25_668, System.currentTimeMillis())))
        val share = GuestShare.Session("wg1", "Provider, Sweden", "AndroidShare_4821", "k7wq2mzp", "192.168.49.1", 41234, 41235, "abc234", "k7wq2mzpxy34")
        val vpns = listOf(RouteTunnel("wg1", "Home (Flint 2)", true), RouteTunnel("wg2", "Provider, Sweden", false))
        val closed = WgMainState(c).apply {
            listOf(wgGeneralInterfaceList, oneWgInterfaceList, wgEmptyView, createFab, importFab, pasteFab, shareFab, providerFab, qrCodeFab, deleteAllFab).forEach { it.visibility = View.GONE }
        }
        val row = WgConfigRowState(c).apply {
            line = "1"; interfaceNameText.text = "Stockholm"; interfaceIdText.text = "(2)"
            interfaceStatus.text = "Connected"; interfaceStatus.visibility = View.VISIBLE; interfaceAppsCount.text = "12 apps"; interfaceSwitch.isChecked = true
            interfaceActiveUptime.text = "Active since 4 min. ago"; interfaceActiveRxTx.text = "4.1 MB"
        }
        val rowOff = WgConfigRowState(c).apply {
            line = "2"; interfaceNameText.text = "Home (Flint 2)"; interfaceIdText.text = "(3)"; interfaceStatus.text = "Off"; interfaceStatus.visibility = View.VISIBLE; interfaceSwitch.isChecked = false
        }
        val main = WgMainState(c).apply { listOf(wgGeneralInterfaceList, oneWgInterfaceList, wgEmptyView).forEach { it.visibility = View.GONE } }
        return linkedMapOf(
            "simple" to { SimpleHomeContent(Samples.simple, true, Samples.apps, Samples.apps.take(2), "192.168.8.1", mockk(relaxed = true), newer = "0.91") },
            "simple-new" to { SimpleHomeContent(SimpleMode.State(), false, Samples.apps, emptyList(), null, mockk(relaxed = true)) },
            "lines" to { RouteMapContent(Samples.map, Samples.apps, mockk(relaxed = true)) },
            "days" to { EarlierContent(Samples.days, EarlierDays.State(), true, mockk(relaxed = true)) },
            "days-busy" to { EarlierContent(Samples.days, EarlierDays.State(EarlierDays.Now.GOING_BACK), true, mockk(relaxed = true)) },
            "days-failed" to { EarlierContent(emptyList(), EarlierDays.State(problem = "password"), true, mockk(relaxed = true)) },
            "why" to { WhyContent(Samples.why, Samples.NOW, mockk(relaxed = true)) },
            "layers" to { LayersContent(Samples.layers, mockk(relaxed = true)) },
            "layers-stopped" to { LayersContent(Samples.layersStopped, mockk(relaxed = true)) },
            "layers-waits" to { LayersContent(Samples.layersWaits, mockk(relaxed = true)) },
            "leak-test" to { LeakTestContent(Samples.leakTest, Samples.map.vpns, true, false, {}, {}, gap = true, watch = RouteWatch.State(System.currentTimeMillis(), 1204)) },
            "leak-watch" to { LeakTestContent(LeakTest.State.Idle, Samples.map.vpns, true, true, {}, {}, gap = false, watch = RouteWatch.State(1, 12, listOf(RouteWatch.Wrong(1, "Chat", "video.example.com", Roads.OUTSIDE, setOf("wg1")), RouteWatch.Wrong(1, "Bank", "203.0.113.7", "wg1", emptySet())))) },
            "export" to { VpnExportContent("Sweden", qrCode("[Interface]")) {} },
            "share-site" to { ShareContent(Shared.Site("example.com"), Samples.map, "example.com now goes: Sweden", { _, _ -> }, {}, {}, {}, {}) },
            "share-vpn" to { ShareContent(Shared.Config(""), Samples.map, null, { _, _ -> }, {}, {}, {}, {}) },
            "more" to { MoreContent(Samples.words, false, Samples.map, true, {}, {}, {}, Samples.past, true) {} },
            "updates" to { UpdateWatchContent(Samples.updates, true) {} },
            "places" to { PlacesContent(Samples.places, "Cafe", false, mockk(relaxed = true)) },
            "packs" to { PacksContent(Samples.map, null, RulePacks.Group(null, listOf("com.example.bank"), emptyList()), Samples.apps.associate { it.packageName to it.name }, null, true, emptySet(), mockk(relaxed = true)) },
            "pack" to { PacksContent(Samples.map, RulePacks.from(Samples.map, "Family"), null, Samples.apps.associate { it.packageName to it.name }, null, true, emptySet(), mockk(relaxed = true)) },
            "simple-down" to { SimpleHomeContent(Samples.down, true, Samples.apps, emptyList(), null, mockk(relaxed = true)) },
            "simple-off" to { SimpleHomeContent(Samples.simple, false, Samples.apps, emptyList(), null, mockk(relaxed = true)) },
            "advanced-top" to { Column(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) { AdvancedHomeTopContent({}, {}) } },
            "advanced-hero" to { AdvancedHeroContent("Protected", "Active since 4 min. ago", true, Samples.map, {}, {}, {}) },
            "activity" to { ActivityContent(Samples.activity, mockk(relaxed = true)) },
            "activity-none" to { ActivityContent(ActivityState(seen = emptyList(), logsOn = false), mockk(relaxed = true)) },
            "app-line" to { Column(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) { LanePicker(AppLane(Samples.map, "wg1")) {} } },
            "app-offline" to { Column(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) { LanePicker(AppLane(Samples.map, Lane.NONE)) {} } },
            "widget-app" to { com.celzero.bravedns.ui.activity.WidgetAppContent(Samples.apps) {} },
            "blocklists" to { BlocklistsContent(lists, 7, mockk<BlocklistActions>(relaxed = true)) },
            "home-dns" to { HomeDnsContent(HomeDns.Settings(true, "192.168.8.1:53", emptyList(), 3, false), "192.168.8.1", listOf(3 to "Home (Flint 2)"), HomeDnsTest.Answered(12), true, {}, {}, {}) },
            "address" to { Column { AddressRoutePicker("wg1", vpns, sharedIpHint = true) {} } },
            "share" to { GuestShareContent(GuestShare.State.On(share), emptyList(), {}, {}) },
            "services" to { VpnProviderContent(null, {}, {}, {}, {}, {}) },
            "service" to { VpnProviderContent(VpnProvider.PURE, {}, {}, {}, {}, {}) },
            "servers" to { VpnServersContent(VpnServersState("Surfshark", "de-fra", Samples.serverPlaces, Samples.serverPlaces[1].id), {}, {}) },
            "servers-none" to { VpnServersContent(VpnServersState("Surfshark", "de-fra", failed = true), {}, {}) },
            "service-here" to { VpnProviderContent(VpnProvider.SURFSHARK, {}, {}, {}, {}, {}, listOf(SwitchableVpn(1, "de-fra", "Surfshark"))) },
            "vpns" to { WgMainContent(closed) },
            "vpns-add" to { WgMainContent(main) },
            "vpns-row" to { Column(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp), Arrangement.spacedBy(12.dp)) { WgConfigRow(row); WgConfigRow(rowOff) } },
            "dns" to { DnsSettingsScreen(DnsSettingsState(), {}, {}) },
            "orbot" to { OrbotSheetContent(OrbotSheetState(c)) },
            "backup" to { BackupRestoreSheetContent(BackupRestoreSheetState(c)) },
            "vpn-details" to { WgDetailContent(WgDetailState(c)) },
            "vpn-editor" to { WgEditorContent(WgEditorState(c)) },
            "vpn-peer" to { WgPeerContent(WgPeerState(c)) },
            "vpn-stats" to { WgStatsContent(WgStatsState(c)) },
            "vpn-hop" to { WgHopContent(WgHopState(c)) },
            "advanced" to { AdvancedSettingsContent(AdvancedSettingsState(c)) },
            "universal" to { UniversalFirewallContent(UniversalFirewallState()) },
            "mode" to { HomeModeContent(HomeModeState(c)) },
            "block-free" to { BlockFreeModeContent(BlockFreeModeState(c)) },
            "configure" to { ConfigureMenuContent(ConfigureMenuState(c)) },
            "firewall-menu" to { FirewallSettingsMenuContent(FirewallSettingsMenuState(c)) },
            "anti-censorship" to { AntiCensorshipContent(AntiCensorshipState()) },
            "about" to { AboutContent(AboutState(c)) },
            "record-types" to { DnsRecordTypesContent(DnsRecordTypesState(c)) },
            "pause" to { PauseScreen(PauseUiState(c).apply { pacTimer.text = "00:12:41" }, Samples.map) },
            "reachability" to { ReachabilityScreen(ReachabilityUiState(c)) },
            "proxies" to { NetworkSettingsScreen(ProxySettingsState(c).layout, title = c.getString(R.string.cd_custom_dns_proxy_name_default)) },
            "settings" to { NetworkSettingsScreen(MiscSettingsState(c).layout, title = c.getString(R.string.title_settings)) },
            "network" to { NetworkSettingsScreen(TunnelSettingsState(c).layout) },
            "app-details" to { com.celzero.bravedns.ui.compose.appdetails.AppDetailsContent(com.celzero.bravedns.ui.compose.appdetails.AppDetailsState()) },
            "home" to { com.celzero.bravedns.ui.compose.home.HomeContent(com.celzero.bravedns.ui.compose.home.HomePresentation(c)) },
            "home-off" to { com.celzero.bravedns.ui.compose.home.HomeContent(homeOff(c)) },
            "log-interval" to { com.celzero.bravedns.ui.compose.home.LogIntervalContent(com.celzero.bravedns.ui.compose.home.LogIntervalPresentation(c)) },
            "report-files" to { BugReportFilesContent(BugReportFilesState(c)) },
            "countries" to { ProxyCountriesSheetContent(ProxyCountriesSheetState(c)) },
            "app-filter" to {
                com.celzero.bravedns.ui.compose.firewallapps.FirewallFilterContent(com.celzero.bravedns.ui.compose.firewallapps.FirewallFilterState().apply {
                    categories = listOf("System Apps", "System Services", "Games"); selectedCategories += "Games"
                })
            },
            "stats-filter" to {
                com.celzero.bravedns.ui.compose.statistics.SummaryFilterSheetContent(
                    com.celzero.bravedns.ui.compose.statistics.SummaryFilterSelection(emptySet()) {}, true) {}
            },
            "stats-empty" to { com.celzero.bravedns.ui.compose.statistics.PagedStatisticsScreen("Most blocked apps", "Last 1 hr", true, null) },
            "vpn-wifi" to { WgSsidContent(WgSsidState(c), null) },
            "welcome" to { WelcomeScreen(WelcomeUiState(), {}, {}) },
            "welcome-apps" to { WelcomeScreen(WelcomeUiState().apply { currentItem = 2 }, {}, {}) },
            "welcome-add" to { WelcomeScreen(WelcomeUiState().apply { currentItem = 3 }, {}, {}) },
            "welcome-start" to { WelcomeScreen(WelcomeUiState().apply { currentItem = 4 }, {}, {}) },
            "vpn-notice" to { VpnNoticeContent({}, {}, {}) },
        )
    }

    /** The home screen before the VPN is started, where most of it is faded. */
    private fun homeOff(c: Context) = com.celzero.bravedns.ui.compose.home.HomePresentation(c).apply {
        fhsFirewallBadgesRow.alpha = OFF_ALPHA
        fhsCardAssist.text = "Firewall"
        fhsCardAssist.alpha = OFF_ALPHA
        fhsCardDnsConnectedDns.text = "DNS · off"
        fhsCardDnsConnectedDns.alpha = OFF_ALPHA
        fhsProxyInactiveTxt.visibility = View.VISIBLE
        fhsCardAllowedApps.text = "Firewall · off"
        fhsCardAllowedApps.alpha = OFF_ALPHA
    }

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h2600dp-xhdpi")
    fun `english, usual size`() = check("en", 1f, Themes.DARK)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h2600dp-xhdpi")
    fun `english, small phone and large text`() = check("en-large", 1.3f, Themes.LIGHT)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "tr-rTR-w360dp-h2600dp-xhdpi")
    fun `turkish, small phone and large text`() = check("tr-large", 1.3f, Themes.TRUE_BLACK)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "de-rDE-w360dp-h2600dp-xhdpi")
    fun `german, small phone and large text`() = check("de-large", 1.3f, Themes.LIGHT)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w360dp-h2600dp-xhdpi")
    fun `french, small phone and large text`() = check("fr-large", 1.3f, Themes.LIGHT_PLUS)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "es-rES-w360dp-h2600dp-xhdpi")
    fun `spanish, small phone and large text`() = check("es-large", 1.3f, Themes.DARK)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "pt-rPT-w360dp-h2600dp-xhdpi")
    fun `portuguese, small phone and large text`() = check("pt-large", 1.3f, Themes.LIGHT_PLUS)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "pt-rBR-w360dp-h2600dp-xhdpi")
    fun `brazilian portuguese, small phone and large text`() = check("pt-br-large", 1.3f, Themes.DARK_PLUS)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h2600dp-xhdpi")
    fun `english, light plus`() = check("en-light-plus", 1f, Themes.LIGHT_PLUS)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h2600dp-xhdpi")
    fun `english, dark plus`() = check("en-dark-plus", 1f, Themes.DARK_PLUS)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h2600dp-xhdpi")
    fun `english, dark frost`() = check("en-dark-frost", 1f, Themes.DARK_FROST)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w800dp-h360dp-land-xhdpi")
    fun `english, phone on its side`() = check("en-side", 1f, Themes.LIGHT_PLUS)

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w900dp-h1200dp-xhdpi")
    fun `english, tablet`() = check("en-tablet", 1f, Themes.LIGHT_PLUS)

    private fun check(name: String, scale: Float, theme: Themes) {
        compose.activity.setTheme(Themes.getTheme(theme.id))
        val all = screens(compose.activity)
        var shown by mutableStateOf(all.keys.first())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                // no Surface here: it would set a text colour that the real screens do not get
                RethinkTheme(wide = shown in WIDE) { Box(Modifier.fillMaxSize().background(if (theme == Themes.DARK_FROST) Color(0xFF101214) else MaterialTheme.colorScheme.background)) { key(shown) { all.getValue(shown)() } } }
            }
        }
        val wrong = mutableListOf<String>()
        for (screen in all.keys) {
            compose.runOnIdle { shown = screen }
            compose.waitForIdle()
            val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
            val picture = compose.onRoot().captureToImage().asAndroidBitmap()
            for (node in texts) {
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                for (l in layouts) problem(l)?.let { wrong += "$screen: $it" }
                val text = layouts.firstOrNull()?.layoutInput?.text?.text.orEmpty()
                if (text.any { it.isLetterOrDigit() } && !disabled(node) && !behind(node) && node.boundsInRoot.height >= node.size.height * 0.9f) {
                    val contrast = contrast(picture, node.boundsInRoot)
                    if (contrast < READABLE) wrong += "$screen: \"${text.take(40)}\" is hard to read, contrast ${"%.1f".format(contrast)}"
                }
            }
            val f = File("build/reports/screens/all/$name-$screen.png").apply { parentFile!!.mkdirs() }
            f.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w900dp-h1200dp-xhdpi")
    fun `a page stays in the middle of a tablet, a small one keeps its size`() {
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        var fill by mutableStateOf(true)
        var wide by mutableStateOf(false)
        compose.setContent { RethinkTheme(wide) { Box((if (fill) Modifier.fillMaxSize() else Modifier.size(200.dp)).testTag("page")) } }
        fun page() = compose.onNodeWithTag("page").getUnclippedBoundsInRoot().let { it.left.value to it.right.value }
        assertEquals(110f to 790f, page())
        compose.runOnIdle { wide = true }
        assertEquals(0f to 900f, page())
        compose.runOnIdle { wide = false; fill = false }
        assertEquals(0f to 200f, page())
    }

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w800dp-h360dp-land-xhdpi")
    fun `on its side, the page stays when the bar comes and goes`() {
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        val anchors = HomeTourAnchors.forActivity(compose.activity)
        var bar by mutableStateOf(false)
        var made = 0
        compose.setContent {
            RethinkTheme(wide = true) {
                HomeChromeLayout(R.id.homeScreenFragment, anchors, {}, WindowInsets(0, 0, 0, 0), showNavigation = bar) {
                    remember { made++ }
                    Box(Modifier.fillMaxSize().testTag("page"))
                }
            }
        }
        compose.onNodeWithTag("root_navigation").assertDoesNotExist()
        compose.runOnIdle { bar = true }
        val page = compose.onNodeWithTag("page").getUnclippedBoundsInRoot()
        val side = compose.onNodeWithTag("root_navigation").getUnclippedBoundsInRoot()
        assertEquals(side.right, page.left)
        assertEquals(360f, page.bottom.value)
        compose.runOnIdle { bar = false }
        compose.waitForIdle()
        assertEquals(1, made)
    }

    /** It lies behind something that is open, and nobody can reach it. */
    private fun behind(node: SemanticsNode): Boolean =
        generateSequence(node.parent) { it.parent }.any { it.config.isClearingSemantics }

    private fun disabled(node: SemanticsNode): Boolean =
        generateSequence(node) { it.parent }.any { it.config.contains(SemanticsProperties.Disabled) }

    /** The strongest contrast in this part of the picture against its most common colour, as WCAG counts it. */
    private fun contrast(picture: Bitmap, bounds: Rect): Double {
        val left = bounds.left.toInt().coerceIn(0, picture.width)
        val top = bounds.top.toInt().coerceIn(0, picture.height)
        val width = bounds.right.toInt().coerceAtMost(picture.width) - left
        val height = bounds.bottom.toInt().coerceAtMost(picture.height) - top
        if (width <= 0 || height <= 0) return Double.MAX_VALUE // scrolled away
        val pixels = IntArray(width * height).also { picture.getPixels(it, 0, width, left, top, width, height) }
        val counts = pixels.toList().groupingBy { it }.eachCount()
        val ground = ColorUtils.setAlphaComponent(counts.maxBy { it.value }.key, 255)
        return counts.keys.maxOf { ColorUtils.calculateContrast(ColorUtils.setAlphaComponent(it, 255), ground) }
    }

    private fun problem(l: TextLayoutResult): String? {
        val text = l.layoutInput.text.text
        if (Regex("%\\d?\\$?[sd]").containsMatchIn(text)) return "placeholder in \"$text\""
        for (i in 0 until l.lineCount - 1) {
            val end = l.getLineEnd(i)
            if (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()) return "word broken in \"${text.take(80)}\" at $end"
        }
        return null
    }

    private companion object {
        /** Pages that fill the whole width, like the home screen. */
        val WIDE = setOf("home", "home-off", "simple", "simple-new", "simple-down", "simple-off", "advanced-hero", "pause")

        /** What WCAG 2 asks of text at level AA. */
        const val READABLE = 4.5
    }
}
