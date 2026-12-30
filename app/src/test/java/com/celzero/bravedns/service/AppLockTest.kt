/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.ui.activity.MiscSettingsActivity.BioMetricType
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class AppLockTest {
    @After
    fun close() = AppLock.close()

    @Test
    fun `without a lock the app is always open`() = assertTrue(AppLock.isOpen(BioMetricType.OFF))

    @Test
    fun `the app opens after unlocking and only for the chosen time`() {
        assertFalse(AppLock.isOpen(BioMetricType.FIFTEEN_MIN))
        AppLock.opened()
        assertTrue(AppLock.isOpen(BioMetricType.FIVE_MIN))
        assertFalse(AppLock.isOpen(BioMetricType.IMMEDIATE))
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        assertFalse(AppLock.isOpen(BioMetricType.FIVE_MIN))
        assertTrue(AppLock.isOpen(BioMetricType.FIFTEEN_MIN))
        AppLock.close()
        assertFalse(AppLock.isOpen(BioMetricType.FIFTEEN_MIN))
    }
}
