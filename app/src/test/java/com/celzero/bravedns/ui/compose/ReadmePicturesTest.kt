/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.compose

import android.app.Application
import android.graphics.Bitmap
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
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.service.BlocklistCatalog
import com.celzero.bravedns.service.Blocklists
import com.celzero.bravedns.service.GuestShare
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.ui.compose.dns.BlocklistActions
import com.celzero.bravedns.ui.compose.dns.BlocklistsContent
import com.celzero.bravedns.ui.compose.dns.HomeDnsContent
import com.celzero.bravedns.ui.compose.dns.HomeDnsTest
import com.celzero.bravedns.ui.compose.rules.AddressRoutePicker
import com.celzero.bravedns.ui.compose.rules.RouteTunnel
import com.celzero.bravedns.ui.compose.wireguard.GuestShareContent
import com.celzero.bravedns.util.Themes
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the screens that docs/ shows. They end up in app/build/reports/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w380dp-h780dp-xxhdpi")
class ReadmePicturesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun picture(name: String, before: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        compose.setContent {
            RethinkTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() } }
        }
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
}
