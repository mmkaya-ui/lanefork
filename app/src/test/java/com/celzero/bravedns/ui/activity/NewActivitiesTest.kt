/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.Places
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.RulePacks
import com.celzero.bravedns.service.UpdateWatch
import com.celzero.bravedns.ui.compose.simple.Samples
import com.celzero.bravedns.util.Themes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens the screens as Android does, not only what they draw. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w380dp-h780dp")
class NewActivitiesTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var state: PersistentState

    @Before
    fun setUp() {
        stopKoin()
        state = PersistentState(context).apply { theme = Themes.DARK.id }
        startKoin { modules(module { single { state } }) }
        mockkObject(Roads, Places, UpdateWatch)
        coEvery { Roads.read() } returns Samples.map
        coEvery { Roads.apps() } returns Samples.apps
        coEvery { Roads.moveSite(any(), any()) } returns true
        coEvery { Places.read() } returns Samples.places
        coEvery { UpdateWatch.read(any()) } returns Samples.updates
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    private fun open(intent: Intent, test: (ActivityScenario<Activity>) -> Unit) {
        val scenario = ActivityScenario.launch<Activity>(intent)
        compose.waitForIdle()
        test(scenario)
        scenario.close()
    }

    private inline fun <reified T : Activity> screen() = Intent(context, T::class.java)

    private fun shared(text: String) = screen<ShareActivity>().setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

    private fun waitFor(tag: String) = compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `each screen opens`() {
        open(screen<MoreActivity>()) { waitFor("more_text") }
        open(screen<PlacesActivity>()) { waitFor("places_off") }
        open(screen<UpdateWatchActivity>()) { waitFor("news_${Samples.chat.uid}") }
        open(screen<PacksActivity>()) { waitFor("pack_Netflix") }
        open(PacksActivity.forPack(context, RulePacks.write(RulePacks.from(Samples.map, "Family")))) { compose.onNodeWithText("Family").assertExists() }
    }

    @Test
    fun `a shared page gets the line that is tapped, and nothing before`() = open(shared("Look at this https://www.example.org/page?x=1")) {
        waitFor("share_wg1")
        compose.onNodeWithText("example.org").assertIsDisplayed()
        coVerify(exactly = 0) { Roads.moveSite(any(), any()) }
        compose.onNodeWithTag("share_wg1").performClick()
        waitFor("share_done")
        coVerify(exactly = 1) { Roads.moveSite("example.org", "wg1") }
    }

    @Test
    fun `a shared file is added only after a tap, and never one of our own`() {
        val file = Uri.parse("content://org.example.files/wg.conf")
        val intent = screen<ShareActivity>().setAction(Intent.ACTION_SEND).setType("application/octet-stream")
        open(Intent(intent).putExtra(Intent.EXTRA_STREAM, file)) {
            waitFor("share_add")
            assertEquals(null, shadowOf(context).nextStartedActivity?.data)
            compose.onNodeWithTag("share_add").performScrollTo().performClick()
            compose.waitForIdle()
            val next = shadowOf(context).nextStartedActivity
            assertEquals(WgMainActivity::class.java.name, next.component?.className)
            assertEquals(file, next.data)
        }
        listOf("file:///data/data/${context.packageName}/files/x", "content://${context.packageName}.provider/x").forEach { own ->
            open(Intent(intent).putExtra(Intent.EXTRA_STREAM, Uri.parse(own))) { compose.onNodeWithTag("share_add").assertDoesNotExist() }
        }
    }

    @Test
    fun `with the app lock on, sharing shows nothing before it is unlocked`() {
        state.biometricAuthType = MiscSettingsActivity.BioMetricType.IMMEDIATE.action
        open(shared("https://www.example.org")) { compose.onNodeWithTag("share_wg1").assertDoesNotExist() }
        coVerify(exactly = 0) { Roads.read() }
    }
}
