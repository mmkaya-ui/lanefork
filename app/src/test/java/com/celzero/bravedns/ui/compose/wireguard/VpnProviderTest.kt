/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.wireguard

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.util.Themes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Signing in to a VPN service happens in the user's browser, never inside this app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w412dp-h915dp-xhdpi")
class VpnProviderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val domains = mapOf(
        VpnProvider.NORD to "nordaccount.com", VpnProvider.SURFSHARK to "surfshark.com", VpnProvider.PROTON to "protonvpn.com",
        VpnProvider.MULLVAD to "mullvad.net", VpnProvider.PURE to "purevpn.com", VpnProvider.IPVANISH to "ipvanish.com",
        VpnProvider.WINDSCRIBE to "windscribe.com", VpnProvider.IVPN to "ivpn.net", VpnProvider.AIR to "airvpn.org")

    @Test fun `every address is encrypted and on the domain of the service`() {
        assertEquals(VpnProvider.entries.toSet(), domains.keys)
        for (p in VpnProvider.entries) {
            assertTrue(p.url, p.url.startsWith("https://"))
            assertTrue(p.url, p.host == domains[p] || p.host.endsWith("." + domains[p]))
        }
    }

    @Test fun `a page opens as a tab of the default browser`() {
        val pm = shadowOf(compose.activity.packageManager)
        val browser = ComponentName("org.example.browser", "Main")
        pm.addActivityIfNotPresent(browser)
        pm.addIntentFilterForActivity(browser, IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT); addCategory(Intent.CATEGORY_BROWSABLE); addDataScheme("http"); addDataScheme("https")
        })
        val i = browserTab(compose.activity, VpnProvider.MULLVAD.url)
        assertEquals(VpnProvider.MULLVAD.url, i.dataString)
        assertEquals("org.example.browser", i.`package`)
        assertTrue(i.extras!!.containsKey("android.support.customtabs.extra.SESSION"))
    }

    @Test fun `without a browser no app is named`() = assertNull(browserTab(compose.activity, VpnProvider.NORD.url).`package`)

    @Test fun `back goes from the steps to the list and then to the VPNs`() {
        val b = WgMainState(compose.activity.apply { setTheme(Themes.getTheme(Themes.DARK.id)) })
        b.providersOpen = true
        b.provider = VpnProvider.IVPN
        b.leaveProvider()
        assertTrue(b.providersOpen); assertNull(b.provider)
        b.leaveProvider()
        assertFalse(b.providersOpen)
    }

    @Test fun `the list leads to the steps of each service`() {
        val calls = mutableListOf<String>()
        var chosen by mutableStateOf<VpnProvider?>(null)
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        compose.setContent {
            RethinkTheme { VpnProviderContent(chosen, { chosen = it }, { calls += "open ${it.name}" }, { calls += "file" }, { calls += "paste" }, { chosen = null }) }
        }
        picture("vpn-services")
        for (p in VpnProvider.entries) {
            compose.onNodeWithTag("prov_${p.name}").performScrollTo().performClick()
            compose.onNodeWithTag("prov_steps").assertIsDisplayed()
            compose.onNodeWithTag("prov_open").performScrollTo().performClick()
            assertEquals("open ${p.name}", calls.last())
            if (p == VpnProvider.SURFSHARK) picture("vpn-service")
            compose.onNodeWithTag("prov_file").performScrollTo().performClick()
            compose.onNodeWithTag("prov_paste").performScrollTo().performClick()
            assertEquals(listOf("file", "paste"), calls.takeLast(2))
            compose.onNodeWithTag("prov_back").performScrollTo().performClick()
        }
        compose.onNodeWithTag("prov_other_file").performScrollTo().performClick()
        assertEquals("file", calls.last())
    }

    private fun picture(name: String) {
        val f = File("build/reports/screens/$name.png").apply { parentFile!!.mkdirs() }
        f.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `a server is found by its country and picked with one tap`() {
        val picked = mutableListOf<String>()
        val places = com.celzero.bravedns.ui.compose.simple.Samples.serverPlaces
        compose.setContent {
            compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
            RethinkTheme { VpnServersContent(VpnServersState("Surfshark", "de-fra", places, places[1].id), {}, { picked += it.city }) }
        }
        compose.onNodeWithTag("server_Frankfurt am Main").performClick()
        assertTrue("already there", picked.isEmpty())
        compose.onNodeWithTag("server_Amsterdam").performClick()
        assertEquals(listOf("Amsterdam"), picked)
    }
}
