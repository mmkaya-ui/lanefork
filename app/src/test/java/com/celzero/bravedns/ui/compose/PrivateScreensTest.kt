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
package com.celzero.bravedns.ui.compose

import android.app.Application
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.celzero.bravedns.R
import com.celzero.bravedns.service.AddressRoute
import com.celzero.bravedns.service.GuestShare
import com.celzero.bravedns.ui.compose.rules.AddressRoutePicker
import com.celzero.bravedns.ui.compose.rules.RouteTunnel
import com.celzero.bravedns.ui.compose.rules.routeSummary
import com.celzero.bravedns.ui.compose.wireguard.GuestShareContent
import com.celzero.bravedns.ui.compose.wireguard.WgMainContent
import com.celzero.bravedns.ui.compose.wireguard.WgMainState
import com.celzero.bravedns.ui.compose.wireguard.WgPasteField
import com.celzero.bravedns.util.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the screens this build adds, in every theme, and uses them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w412dp-h915dp-xhdpi")
class PrivateScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val home = GuestShare.WgTunnel("wg1", "Home (Flint 2)")
    private val travel = GuestShare.WgTunnel("wg2", "Provider")
    private val tunnels = listOf(RouteTunnel("wg1", "Home (Flint 2)", true), RouteTunnel("wg2", "Provider", false))
    private val session =
        GuestShare.Session("wg1", "Home (Flint 2)", "AndroidShare_4821", "k7wq2mzp", "192.168.49.1", 41234, 41235, "abc234", "k7wq2mzpxy34")

    private fun show(theme: Themes = Themes.DARK, content: @Composable () -> Unit) {
        compose.activity.setTheme(Themes.getTheme(theme.id))
        compose.setContent { RethinkTheme { Surface(color = MaterialTheme.colorScheme.background) { content() } } }
        compose.waitForIdle()
    }

    // kept with the test reports, to look at what the screens look like
    private fun picture(name: String) {
        val dir = File("build/reports/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun everything(theme: Themes) =
        show(theme) {
            Column {
                AddressRoutePicker("removed", tunnels, sharedIpHint = true) {}
                GuestShareContent(GuestShare.State.Failed(R.string.guest_err_wifi), listOf(home to true, travel to false), {}, {})
            }
        }

    @Test fun `light theme has every color`() = everything(Themes.LIGHT)

    @Test fun `dark theme has every color`() = everything(Themes.DARK)

    @Test fun `true black theme has every color`() = everything(Themes.TRUE_BLACK)

    @Test fun `light plus theme has every color`() = everything(Themes.LIGHT_PLUS)

    @Test fun `dark plus theme has every color`() = everything(Themes.DARK_PLUS)

    @Test fun `frost theme has every color`() = everything(Themes.DARK_FROST)

    @Test
    fun `picking a vpn for an address`() {
        var spec by mutableStateOf("")
        show { AddressRoutePicker(spec, tunnels, sharedIpHint = true) { spec = it?.encode().orEmpty() } }

        compose.onNodeWithTag("route_via").performClick()
        // nothing is stored until a vpn is picked
        assertEquals("", spec)
        compose.onNodeWithTag("route_tunnel_wg2").performClick()
        assertEquals("wg2", spec)
        compose.onNodeWithTag("route_tunnel_wg2").assertIsNotEnabled()
        compose.onNodeWithTag("route_tunnel_wg1").performClick()
        assertEquals("wg2+wg1", spec)
        picture("address")
        compose.onNodeWithTag("route_fallback").performClick()
        assertEquals("wg2+wg1+direct", spec)
        compose.onNodeWithTag("route_avoid").performClick()
        assertEquals("!wg2+wg1", spec)
        compose.onNodeWithTag("route_direct").performClick()
        assertEquals("direct", spec)
        compose.onNodeWithTag("route_auto").performClick()
        assertEquals("", spec)
    }

    @Test
    fun `an address whose vpn was deleted says so`() {
        show { AddressRoutePicker("removed", tunnels, sharedIpHint = false) {} }
        compose.onNodeWithTag("route_removed").assertIsDisplayed()
        assertEquals(compose.activity.getString(R.string.route_summary_removed), routeSummary(compose.activity, "removed", tunnels))
        assertNull(routeSummary(compose.activity, "", tunnels))
    }

    @Test
    fun `only a vpn with dns can be shared`() {
        var started: GuestShare.WgTunnel? = null
        show { GuestShareContent(GuestShare.State.Off, listOf(travel to false, home to true), { started = it }, {}) }
        compose.onNodeWithTag("guest_wg2").assertIsNotEnabled()
        picture("share-setup")
        compose.onNodeWithTag("guest_start").performClick()
        assertEquals(home, started)
    }

    @Test
    fun `sharing shows how to join`() {
        var stopped = false
        show { GuestShareContent(GuestShare.State.On(session), emptyList(), {}, { stopped = true }) }
        compose.onNodeWithText("192.168.49.1", substring = true).performScrollTo().assertIsDisplayed()
        picture("share-on")
        compose.onNodeWithTag("guest_stop").performScrollTo().performClick()
        assertEquals(true, stopped)
    }

    @Test
    fun `the vpn list offers paste and share`() {
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        val state = WgMainState(compose.activity)
        listOf(state.wgGeneralInterfaceList, state.oneWgInterfaceList, state.wgEmptyView, state.deleteAllFab).forEach { it.visibility = View.GONE }
        val tapped = mutableListOf<String>()
        state.pasteFab.setOnClickListener { tapped += "paste" }
        state.shareFab.setOnClickListener { tapped += "share" }
        show { WgMainContent(state) }
        picture("vpn-list")
        compose.onNodeWithContentDescription(state.pasteFab.text.toString()).assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription(state.shareFab.text.toString()).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("paste", "share"), tapped) }
    }

    // Robolectric never settles once a dialog holds a text field, even a bare one, so the field is
    // tested without its dialog.
    @Test
    fun `pasting a config`() {
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        val state = WgMainState(compose.activity)
        show { WgPasteField(state) }
        compose.onNodeWithTag("wg_paste_text").performTextInput("[Interface]")
        compose.runOnIdle { assertEquals("[Interface]", state.pasteText) }
    }
}
