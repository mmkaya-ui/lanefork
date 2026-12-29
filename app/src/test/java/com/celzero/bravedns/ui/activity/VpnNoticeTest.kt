/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.backup.RestoreAgent
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnNotice
import com.celzero.bravedns.util.Themes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowVpnService

/** Google Play: nothing starts before the user has agreed, and only a tap on the button is a yes. The whole app does not ask. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h640dp")
class VpnNoticeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var state: PersistentState
    private var open: ActivityController<out Activity>? = null

    @Before
    fun setUp() {
        stopKoin()
        ShadowVpnService.setPrepareResult(Intent("vpn.consent"))
        state = PersistentState(context).apply { theme = Themes.DARK.id; homeStyle = "advanced" }
        startKoin { modules(module { single { state } }) }
    }

    @After
    fun tearDown() {
        open?.pause()?.stop()?.destroy()
        stopKoin()
    }

    private fun <T : Activity> open(type: Class<T>): T {
        val c = Robolectric.buildActivity(type)
        open = c
        c.setup()
        compose.waitForIdle()
        return c.get()
    }

    private fun Activity.isNotice(intent: Intent?) = intent?.component?.className == VpnNoticeActivity::class.java.name

    @Test
    fun `only the edition for Google Play asks, and once`() {
        assertEquals(!BuildConfig.AD_BLOCKING, BuildConfig.VPN_NOTICE)
        assertEquals(BuildConfig.VPN_NOTICE, VpnNotice.isOwed(state))
        VpnNotice.agree(state)
        assertFalse(VpnNotice.isOwed(state))
        assertFalse(VpnNotice.isOwed(PersistentState(context)))
    }

    @Test
    fun `a tap on agree is a yes, and both answers are in view at once`() {
        val a = open(VpnNoticeActivity::class.java)
        compose.onNodeWithTag("notice_later").assertIsDisplayed()
        compose.onNodeWithTag("notice_agree").assertIsDisplayed().performClick()
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode)
        assertTrue(a.isFinishing)
        assertFalse(state.vpnNoticeOwed)
    }

    @Test
    fun `not now is a no`() {
        val a = open(VpnNoticeActivity::class.java)
        compose.onNodeWithTag("notice_later").performClick()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertTrue(a.isFinishing)
        assertTrue(state.vpnNoticeOwed)
    }

    @Test
    fun `going back is a no`() {
        val a = open(VpnNoticeActivity::class.java)
        a.onBackPressedDispatcher.onBackPressed()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
        assertTrue(a.isFinishing)
        assertTrue(state.vpnNoticeOwed)
    }

    @Test
    fun `the privacy policy opens without an answer`() {
        val a = open(VpnNoticeActivity::class.java)
        compose.onNodeWithTag("notice_privacy").performScrollTo().performClick()
        assertTrue(shadowOf(a).nextStartedActivity.dataString!!.endsWith("PRIVACY.md"))
        assertFalse(a.isFinishing)
        assertTrue(state.vpnNoticeOwed)
    }

    private fun welcomeOnLastPage(): WelcomeActivity {
        val a = open(WelcomeActivity::class.java)
        compose.onNodeWithTag("welcome.skip").performClick()
        compose.waitForIdle()
        return a
    }

    @Test
    fun `at the first start the notice comes before the question of Android`() {
        val a = welcomeOnLastPage()
        compose.onNodeWithTag("welcome.next").performClick()
        val first = shadowOf(a).nextStartedActivityForResult.intent
        assertEquals(BuildConfig.VPN_NOTICE, a.isNotice(first))
        if (!BuildConfig.VPN_NOTICE) return
        VpnNotice.agree(state)
        shadowOf(a).receiveResult(first, Activity.RESULT_OK, null)
        assertEquals("vpn.consent", shadowOf(a).nextStartedActivityForResult.intent.action)
    }

    @Test
    fun `a no at the first start asks nothing else and starts nothing`() {
        if (!BuildConfig.VPN_NOTICE) return
        val a = welcomeOnLastPage()
        compose.onNodeWithTag("welcome.next").performClick()
        val notice = shadowOf(a).nextStartedActivityForResult.intent
        assertTrue(a.isNotice(notice))
        shadowOf(a).receiveResult(notice, Activity.RESULT_CANCELED, null)
        compose.waitForIdle()
        assertNull(shadowOf(a).nextStartedActivityForResult)
        assertFalse(a.isFinishing)
        // the button still works
        compose.onNodeWithTag("welcome.next").performClick()
        assertTrue(a.isNotice(shadowOf(a).nextStartedActivityForResult.intent))
    }

    @Test
    fun `a yes on another phone does not come with a backup`() {
        assertFalse(RestoreAgent.isBackupablePref("vpn_notice_owed"))
        VpnNotice.agree(state)
        assertTrue(PreferenceManager.getDefaultSharedPreferences(context).contains("vpn_notice_owed"))
    }
}
