/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.os.SystemClock
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class PauseTimerTest {
    @Before
    fun setUp() {
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        mockkObject(VpnController)
        every { VpnController.isAppPaused() } returns true
        every { VpnController.resumeApp() } just Runs
    }

    @After
    fun tearDown() {
        PauseTimer.stop()
        unmockkAll()
    }

    @Test
    fun `a phone that slept through the pause ends it as soon as it wakes`() {
        PauseTimer.start(PauseTimer.DEFAULT_PAUSE_TIME_MS)
        Thread.sleep(1500)
        verify(exactly = 0) { VpnController.resumeApp() }

        ShadowSystemClock.advanceBy(Duration.ofMinutes(16))
        verify(timeout = 5000, exactly = 1) { VpnController.resumeApp() }
    }

    @Test
    fun `time added counts, and a pause that was stopped resumes nothing`() {
        val begin = SystemClock.elapsedRealtime()
        PauseTimer.start(PauseTimer.DEFAULT_PAUSE_TIME_MS)
        PauseTimer.addDuration(PauseTimer.PAUSE_VPN_EXTRA_MILLIS)
        ShadowSystemClock.advanceBy(Duration.ofMillis(begin + PauseTimer.DEFAULT_PAUSE_TIME_MS + 1000 - SystemClock.elapsedRealtime()))
        Thread.sleep(1500)
        verify(exactly = 0) { VpnController.resumeApp() }

        PauseTimer.stop()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        Thread.sleep(1500)
        verify(exactly = 0) { VpnController.resumeApp() }
    }
}
