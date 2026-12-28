/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.compose.controls

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.util.Themes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A switch, checkbox or radio button that was tapped must look like one that was always that way. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w412dp-h915dp-xhdpi")
class CompoundToggleTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun `every control in dark theme`() = every(Themes.DARK)

    @Test fun `every control in light theme`() = every(Themes.LIGHT)

    @Test fun `every control in black theme`() = every(Themes.TRUE_BLACK)

    /** The finger leaves a ripple and a pressed look behind, and both must fade. */
    @Test fun `a real tap leaves no mark`() {
        compose.activity.setTheme(Themes.getTheme(Themes.DARK.id))
        val kinds = originalCompoundSpecs.entries.filter { it.key in sources }.distinctBy { it.value.kind }.map { it.key }
        var source by mutableStateOf(kinds.first())
        var on by mutableStateOf(false)
        var fresh by mutableIntStateOf(0)
        compose.setContent {
            RethinkTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column {
                        Box(Modifier.testTag("tapped")) { key(source) { Control(source, on) { on = !on } } }
                        Box(Modifier.testTag("fresh")) { key(source, fresh) { Control(source, on) {} } }
                    }
                }
            }
        }
        for (name in kinds) {
            compose.runOnIdle { source = name; on = false }
            repeat(3) {
                compose.onNodeWithTag("tapped").performTouchInput { click() }
                compose.mainClock.advanceTimeBy(2_000)
                org.robolectric.shadows.ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
                compose.runOnIdle { fresh++ }
                compose.waitForIdle()
                assertEquals("$name after tap ${it + 1}", it % 2 == 0, on)
                assertEquals("$name after tap ${it + 1}", pixels("fresh"), pixels("tapped"))
            }
        }
    }

    private val sources = originalCompoundSpecs.filterValues { it.kind !in listOf(OriginalCompoundKind.SeekBar, OriginalCompoundKind.Slider) }.keys

    private fun every(theme: Themes) {
        compose.activity.setTheme(Themes.getTheme(theme.id))
        var source by mutableStateOf(sources.first())
        var on by mutableStateOf(false)
        var fresh by mutableIntStateOf(0)
        compose.setContent {
            RethinkTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column {
                        Box(Modifier.testTag("tapped")) { key(source) { Control(source, on) } }
                        Box(Modifier.testTag("fresh")) { key(source, fresh) { Control(source, on) } }
                    }
                }
            }
        }
        val wrong = mutableListOf<String>()
        for (name in sources) {
            compose.runOnIdle { source = name; on = false; fresh++ }
            // off to on, back to off, and on again, as when one goes through a list and returns
            for (state in listOf(true, false, true)) {
                compose.runOnIdle { on = state }
                compose.mainClock.advanceTimeBy(1_000)
                compose.runOnIdle { fresh++ }
                compose.waitForIdle()
                if (pixels("tapped") != pixels("fresh")) wrong += "$name ${if (state) "on" else "off"}"
            }
        }
        assertEquals("Look wrong after a tap: ${wrong.size}", emptyList<String>(), wrong)
    }

    @androidx.compose.runtime.Composable
    private fun Control(source: String, on: Boolean, onTap: () -> Unit = {}) {
        when (originalCompoundSpecs.getValue(source).kind) {
            OriginalCompoundKind.MaterialSwitch -> OriginalSwitch(source, on, { onTap() })
            OriginalCompoundKind.MaterialRadioButton, OriginalCompoundKind.AppCompatRadioButton -> OriginalRadioButton(source, on, { onTap() })
            else -> OriginalCheckbox(source, on, { onTap() })
        }
    }

    private fun pixels(tag: String): List<Int> {
        val b = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        return IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }.asList()
    }
}
