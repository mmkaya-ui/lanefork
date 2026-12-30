/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [28])
class PauseAlarmTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).scheduledAlarms
    private val settings = mockk<PersistentState>(relaxed = true)

    @Before
    fun setUp() {
        stopKoin()
        startKoin { modules(module { single { settings } }) }
        mockkObject(VpnController, PauseTimer)
        every { VpnController.resumeApp() } just Runs
        every { VpnController.start(any(), any()) } just Runs
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    private fun ring(paused: Boolean, over: Boolean = true, tunnel: Boolean = false, on: Boolean = true) {
        every { VpnController.isAppPaused() } returns paused
        every { VpnController.hasTunnel() } returns tunnel
        every { PauseTimer.end() } returns SystemClock.elapsedRealtime() + if (over) 0 else 60_000
        every { settings.getVpnEnabled() } returns on
        PauseAlarm.Ring().onReceive(context, Intent())
    }

    @Test
    fun `there is one alarm, at the end of the pause, and none once it is over`() {
        PauseAlarm.set(context, 1_000_000)
        PauseAlarm.set(context, 1_060_000)
        assertEquals(listOf(1_060_000L), alarms.map { it.triggerAtMs })
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarms.single().type)
        PauseAlarm.cancel(context)
        assertEquals(0, alarms.size)
    }

    @Test
    fun `it resumes a pause that is over, and leaves a longer one alone`() {
        ring(paused = true, over = false)
        verify(exactly = 0) { VpnController.resumeApp() }
        ring(paused = true)
        verify(exactly = 1) { VpnController.resumeApp() }
        verify(exactly = 0) { VpnController.start(any(), any()) }
    }

    @Test
    fun `it starts the vpn again if android closed the app, but never one that was switched off or runs`() {
        ring(paused = false, on = false)
        ring(paused = false, tunnel = true)
        verify(exactly = 0) { VpnController.start(any(), any()) }
        ring(paused = false)
        verify(exactly = 1) { VpnController.start(any(), true) }
        verify(exactly = 0) { VpnController.resumeApp() }
    }
}
