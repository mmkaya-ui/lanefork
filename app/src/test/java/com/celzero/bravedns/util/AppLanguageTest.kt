/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.util

import android.app.Application
import android.app.LocaleManager
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.R
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS")
class AppLanguageTest {
    private val c = ApplicationProvider.getApplicationContext<Application>()
    private val before = Locale.getDefault()

    @After fun end() = Locale.setDefault(before)

    @Test
    fun `what is drawn without a screen speaks the language of the app`() {
        AppLanguage.apply(c)
        assertEquals("You are protected", c.getString(R.string.hero_on))
        c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags("tr-TR")
        AppLanguage.apply(c)
        assertEquals("Korunuyorsun", c.getString(R.string.hero_on))
        // numbers and dates as well
        assertEquals("tr", Locale.getDefault().language)
        // back to the language of the phone
        c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
        AppLanguage.apply(c)
        assertEquals("You are protected", c.getString(R.string.hero_on))
    }
}
