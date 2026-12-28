/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.util

import android.app.Application
import android.content.Context
import android.view.ContextThemeWrapper
import com.celzero.bravedns.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Android's expanded dark theme inverts the windows whose theme has android:isLightTheme set, which
 * breaks highlights and selected states. No screen, sheet or dialog may be left open to that.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ThemeInversionTest {
    private fun Context.flag(attr: Int): Boolean? =
        obtainStyledAttributes(intArrayOf(attr)).run { (if (hasValue(0)) getBoolean(0, true) else null).also { recycle() } }

    private fun check(night: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        val inverted = mutableListOf<String>()
        fun look(name: String, context: Context) {
            if (context.flag(android.R.attr.isLightTheme) != false) inverted += name
        }
        look("start", ContextThemeWrapper(app, R.style.AppThemeInitial))
        look("dialog activity", ContextThemeWrapper(app, R.style.AppThemeDialog))
        for (theme in Themes.entries) {
            val screen = ContextThemeWrapper(app, R.style.AppThemeInitial)
            screen.theme.applyStyle(Themes.getCurrentTheme(night, theme.id), true)
            look("screen $theme", screen)
            look("sheet $theme", ContextThemeWrapper(screen, Themes.getBottomSheetCurrentTheme(night, theme.id)))
            look("dialog $theme", MaterialAlertDialogBuilder(screen, R.style.App_Dialog_NoDim).context)
            // what Material's own widgets go by must still tell light from dark
            assertEquals("$theme", Themes.isActivityLightTheme(night, theme.id), screen.flag(androidx.appcompat.R.attr.isLightTheme))
        }
        assertEquals(emptyList<String>(), inverted)
    }

    @Test @Config(qualifiers = "night") fun `nothing is inverted at night`() = check(true)

    @Test @Config(qualifiers = "notnight") fun `nothing is inverted by day`() = check(false)
}
