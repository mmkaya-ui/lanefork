/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.utilities.PauseScreen
import com.celzero.bravedns.ui.compose.utilities.PauseUiState
import com.celzero.bravedns.ui.tour.GuidedTourManager
import com.celzero.bravedns.util.Themes
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The clock stands on the dark top of the home screen, and has to stay readable there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w400dp-h700dp-mdpi")
class ClockTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val clock = 40

    private fun show(page: @Composable () -> Unit) {
        compose.activity.setTheme(Themes.getTheme(Themes.LIGHT.id))
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent { RethinkTheme(wide = true) { page() } }
        compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, clock, 0, 0)).build()
            ViewCompat.dispatchApplyWindowInsets(compose.activity.window.decorView, insets)
        }
        compose.waitForIdle()
    }

    private fun behindClock(): Set<Color> = compose.onRoot().captureToImage().toPixelMap().let { p ->
        (5 until p.width step 13).flatMap { x -> listOf(p[x, 2], p[x, clock - 3]) }.toSet()
    }

    private fun lightSigns(): Boolean = !WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView).isAppearanceLightStatusBars

    @Test fun `the dark top reaches the edge, also once the page is moved up`() {
        show { SimpleHomeContent(Samples.simple, true, Samples.apps, emptyList(), null, mockk(relaxed = true)) }
        assertEquals(setOf(Paint.Navy), behindClock())
        assertTrue(lightSigns())
        assertTrue(compose.onNodeWithTag("status").fetchSemanticsNode().boundsInRoot.top >= clock)
        compose.onNodeWithTag("to_advanced").performScrollTo()
        assertTrue(compose.onNodeWithTag("status").fetchSemanticsNode().positionInRoot.y < 0)
        assertEquals(setOf(Paint.Navy), behindClock())
    }

    @Test fun `the same during a pause`() {
        show { PauseScreen(PauseUiState(compose.activity), Samples.map) }
        assertEquals(setOf(Paint.Navy), behindClock())
    }

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w800dp-h1000dp-mdpi")
    fun `on a wide screen the clock stands above the dark top`() {
        show { SimpleHomeContent(Samples.simple, true, Samples.apps, emptyList(), null, mockk(relaxed = true)) }
        assertFalse(Paint.Navy in behindClock())
        assertFalse(lightSigns())
    }

    @Test fun `the tour of the cards is only for the view that has them`() {
        val state = mockk<PersistentState>()
        every { state.guidedTourCompleted } returns false
        every { state.homeStyle } returns SimpleMode.SIMPLE
        assertFalse(GuidedTourManager.shouldShowTour(state))
        every { state.homeStyle } returns SimpleMode.ADVANCED
        assertTrue(GuidedTourManager.shouldShowTour(state))
    }
}
