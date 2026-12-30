/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.app.Application
import android.content.Intent
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.wireguard.Config
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as With
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@With(sdk = [35], application = Application::class, qualifiers = "en-rUS-w380dp-h780dp")
class WgKeyEditorTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        stopKoin()
        val state = PersistentState(context).apply { theme = Themes.DARK.id }
        startKoin { modules(module { single { state } }) }
        mockkObject(WireguardManager)
        every { WireguardManager.getConfigById(1) } returns
            mockk<Config>(relaxed = true) { every { getName() } returns "Home"; every { getInterface() } returns null }
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `no pictures are taken of the key, and what was typed outlasts a look at another app`() {
        val intent = Intent(context, WgConfigEditorActivity::class.java).putExtra(WgConfigEditorActivity.INTENT_EXTRA_WG_ID, 1)
        ActivityScenario.launch<WgConfigEditorActivity>(intent).use { screen ->
            screen.onActivity { assertTrue(it.window.attributes.flags and FLAG_SECURE != 0) }
            waitFor("Home")
            compose.onNodeWithText("Home").performTextReplacement("Cabin")

            screen.moveToState(Lifecycle.State.CREATED)
            screen.moveToState(Lifecycle.State.RESUMED)
            verify(timeout = 5_000, exactly = 2) { WireguardManager.getConfigById(1) }
            compose.waitForIdle()
            Thread.sleep(200)
            compose.waitForIdle()
            compose.onNodeWithText("Cabin").assertExists()
        }
    }
}
