/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.celzero.bravedns.R
import com.celzero.bravedns.service.BlocklistCatalog
import com.celzero.bravedns.service.Blocklists
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.ui.compose.dns.BlocklistActions
import com.celzero.bravedns.ui.compose.dns.BlocklistsContent
import com.celzero.bravedns.ui.compose.dns.HomeDnsContent
import com.celzero.bravedns.ui.compose.dns.HomeDnsTest
import com.celzero.bravedns.ui.compose.help.HelpIcon
import com.celzero.bravedns.ui.compose.help.helpFor
import com.celzero.bravedns.ui.compose.help.helpTexts
import com.celzero.bravedns.util.Themes
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The screens for blocklists and the DNS server at home, and the explanations behind the "?". */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w412dp-h915dp-xhdpi")
class NewScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val act = object : BlocklistActions {
        override fun turnOn(id: String, optimized: Boolean) { calls += "on $id $optimized" }
        override fun turnOff(id: String) { calls += "off $id" }
        override fun pause(paused: Boolean) { calls += "pause $paused" }
        override fun updateNow() { calls += "update" }
        override fun updateEvery(days: Int) { calls += "every $days" }
        override fun addOwn(name: String, url: String) = url.startsWith("https://").also { calls += "own $name $url" }
        override fun check(name: String) = if (name == "ads.example") listOf("HaGeZi Pro") else emptyList()
        override fun open(page: String) { calls += "open $page" }
    }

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

    private fun lists(tag: String) = compose.onNodeWithTag("bl_lists").performScrollToNode(hasTestTag(tag)).let { compose.onNodeWithTag(tag) }

    @Test
    fun `first list is one tap away`() {
        show { BlocklistsContent(Blocklists.State(), 7, act) }
        picture("blocklists_start")
        compose.onNodeWithTag("bl_start").performClick()
        assertEquals(listOf("on ${BlocklistCatalog.RECOMMENDED} true"), calls)
        compose.onAllNodesWithTag("bl_on").assertCountEquals(0)
    }

    @Test
    fun `lists can be paused, updated, switched and checked`() {
        // with a list against ads and one of the user's own, which the edition for Google Play does not have
        org.junit.Assume.assumeTrue(com.celzero.bravedns.BuildConfig.AD_BLOCKING)
        val id = BlocklistCatalog.RECOMMENDED
        val state = Blocklists.State(
            listOf(Blocklists.Choice(id, optimized = true), Blocklists.Choice("own_1", name = "Mine", url = "https://example.com/l.txt")),
            mapOf(id to Blocklists.ListState(240_229, 25_668, 1_700_000_000_000L), "own_1" to Blocklists.ListState(problem = Blocklists.Problem.NETWORK))
        )
        show { BlocklistsContent(state, 7, act) }
        compose.onNodeWithTag("bl_on").performClick()
        lists("bl_update").performClick()
        lists("bl_days_1").performClick()
        lists("bl_group_ADS").performClick()
        picture("blocklists_on")
        lists("bl_full_$id").performClick()
        lists("bl_problem").assertIsDisplayed()
        lists("bl_own_url").performTextInput("http://example.com/x")
        lists("bl_own_add").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.bl_own_url_wrong)).assertExists()
        lists("bl_check").performTextInput("ads.example")
        lists("bl_check_result").assertTextContains("HaGeZi Pro", substring = true)
        assertEquals(listOf("pause true", "update", "every 1", "on $id false", "own  http://example.com/x"), calls)
    }

    @Test
    fun `home server starts with the router and is saved as entered`() {
        val saved = mutableListOf<HomeDns.Settings>()
        val tested = mutableListOf<String>()
        show(Themes.LIGHT) {
            HomeDnsContent(HomeDns.Settings(), "192.168.8.1", listOf(3 to "Flint 2"), HomeDnsTest.Answered(12), true, { tested += it }, { saved += it }, {})
        }
        picture("home_dns")
        compose.onNodeWithTag("home_test").performScrollTo().performClick()
        assertEquals(listOf("192.168.8.1:53"), tested)
        compose.onAllNodesWithTag("home_location").assertCountEquals(0)
        val names = com.celzero.bravedns.BuildConfig.WIFI_NAMES
        if (names) {
            compose.onNodeWithTag("home_wifi").performScrollTo().performTextInput("Attic, Garden")
            compose.onNodeWithTag("home_location").assertExists()
        } else compose.onAllNodesWithTag("home_wifi").assertCountEquals(0)
        compose.onNodeWithTag("home_vpn_3").performScrollTo().performClick()
        compose.onNodeWithTag("home_strict").performScrollTo().performClick()
        compose.onNodeWithTag("home_save").performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf(HomeDns.Settings(true, "192.168.8.1:53", if (names) listOf("Attic", "Garden") else emptyList(), 3, true)), saved)

        compose.onNodeWithTag("home_server").performScrollTo().performTextReplacement("router")
        compose.onNodeWithTag("home_save").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("home_test").assertIsNotEnabled()
        compose.onNodeWithTag("home_router").performScrollTo().performClick()
        compose.onNodeWithTag("home_save").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `question mark explains the setting and closes again`() {
        val (title, help) = helpTexts.entries.first()
        show { Column { HelpIcon(title); HelpIcon("no such setting") } }
        compose.onAllNodesWithTag("help").assertCountEquals(1)
        compose.onNodeWithTag("help").performClick()
        compose.onNodeWithText(compose.activity.getString(help)).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.help_close)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("help").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText(compose.activity.getString(help)).assertDoesNotExist()
    }

    @Test
    fun `every explanation is there in every full language`() {
        val app = compose.activity
        val others = listOf("tr", "de", "fr", "es", "pt", "pt-BR").associateWith { app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(it)) }) }
        helpTexts.forEach { (title, help) ->
            val name = app.resources.getResourceEntryName(help)
            assertTrue(name, app.getString(help).length > 20)
            others.forEach { (language, words) -> assertNotEquals("$language $name", app.getString(help), words.getString(help)) }
            // the menu "Firewall" and the mode "Firewall" have the same name
            if (title != R.string.app_mode_firewall) assertEquals(name, help, helpFor(app.resources, app.getString(title)))
        }
        assertNull(helpFor(app.resources, "no such setting"))
    }
}
