/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class EngineWarningTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        mockkObject(VpnController)
        every { VpnController.onEngineFailure(any()) } just Runs
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun `a warning is shown on a channel that exists, and the engine is started again`() {
        EngineWarning.report(context, "console", "out of\nmemory")

        assertNotNull(manager.getNotificationChannel(EngineWarning.CHANNEL))
        val shown = shadowOf(manager).getNotification(BraveVPNService.NW_ENGINE_NOTIFICATION_ID)
        assertEquals(EngineWarning.CHANNEL, shown.channelId)
        assertEquals("out of\nmemory", shown.extras.getString(Notification.EXTRA_TITLE))
        verify(exactly = 1) { VpnController.onEngineFailure("goNotif(console): out of memory") }
    }

    @Test
    fun `a warning without words shows nothing, but still counts as a failure`() {
        EngineWarning.report(context, "memLog", " ")
        assertEquals(0, shadowOf(manager).size())
        verify(exactly = 1) { VpnController.onEngineFailure("goNotif(memLog): ") }
    }
}
