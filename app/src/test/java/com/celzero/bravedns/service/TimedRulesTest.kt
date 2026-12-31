/*
 * Copyright 2026 mmkaya-ui
 *
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.celzero.bravedns.database.CustomDomain
import com.celzero.bravedns.service.DomainRulesManager.Status
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a timed exception replaces comes back when it ends, and nothing else changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TimedRulesTest {
    private val rules = mutableMapOf<Pair<Int, String>, CustomDomain>()
    private var stored = ""
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val settings = mockk<PersistentState>(relaxed = true)
        every { settings.timedRules } answers { stored }
        every { settings.timedRules = any() } answers { stored = firstArg() }
        replace("persistentState\$delegate", settings)
        replace("context\$delegate", context)

        mockkObject(DomainRulesManager, VpnController)
        coEvery { DomainRulesManager.ensureLoaded() } just Runs
        coEvery { DomainRulesManager.getObj(any(), any()) } answers { rules[firstArg<Int>() to secondArg<String>()] }
        coEvery { DomainRulesManager.deleteDomain(any()) } answers { firstArg<CustomDomain>().let { rules.remove(it.uid to it.domain) } }
        coEvery { DomainRulesManager.changeStatus(any(), any(), any(), any(), any()) } answers { put(arg(1), arg(0), arg(4)) }
        coEvery { VpnController.closeConnectionsIfNeeded(any<Int>(), any()) } just Runs
        every { VpnController.refreshNotification() } just Runs
    }

    @After
    fun tearDown() {
        before.forEach { (name, value) -> replace(name, value) }
        unmockkAll()
    }

    // the object outlives this class, and what it was given by another test is put back afterwards
    private val before = mutableMapOf<String, Any?>()

    private fun replace(name: String, value: Any?) {
        val lazy = TimedRules.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(TimedRules)!!
        val held = lazy.javaClass.getDeclaredField("_value").apply { isAccessible = true }
        before.putIfAbsent(name, held.get(lazy))
        held.set(lazy, value)
    }

    private fun put(uid: Int, name: String, status: Status, vpn: String? = null) {
        val was = rules[uid to name]
        rules[uid to name] = CustomDomain(name, uid, "", 0, status.id, vpn ?: was?.proxyId.orEmpty(), "", 0L, 0L, 1L)
    }

    private fun status(name: String, uid: Int = APP) = rules[uid to name]?.let { Status.getStatus(it.status) }

    private fun waiting() = WorkManager.getInstance(context).getWorkInfosForUniqueWork("timed_rules").get().filter { it.state == WorkInfo.State.ENQUEUED }

    @Test
    fun `an exception ends and leaves nothing behind`() = runBlocking {
        TimedRules.allow("a.com", APP, HOUR)
        assertEquals(Status.TRUST, status("a.com"))
        assertEquals(1, waiting().size)

        TimedRules.sweep(System.currentTimeMillis())
        assertEquals("not over yet", Status.TRUST, status("a.com"))

        TimedRules.sweep(System.currentTimeMillis() + HOUR + 1)
        assertEquals(null, status("a.com"))
        assertTrue(TimedRules.current(0).isEmpty())
        assertTrue(waiting().isEmpty())
    }

    @Test
    fun `the rule from before comes back, also when the time was made longer`() = runBlocking {
        put(APP, "a.com", Status.BLOCK)
        TimedRules.allow("a.com", APP, HOUR)
        TimedRules.allow("a.com", APP, 2 * HOUR)
        assertEquals(1, TimedRules.current().size)
        TimedRules.sweep(System.currentTimeMillis() + HOUR + 1)
        assertEquals(Status.TRUST, status("a.com"))
        TimedRules.end(TimedRules.current().single())
        assertEquals(Status.BLOCK, status("a.com"))
    }

    @Test
    fun `a rule that sends the website through a VPN stays`() = runBlocking {
        TimedRules.allow("a.com", APP, HOUR)
        put(APP, "a.com", Status.TRUST, vpn = "wg3")
        TimedRules.sweep(System.currentTimeMillis() + HOUR + 1)
        assertEquals(Status.NONE, status("a.com"))
        assertEquals("wg3", rules[APP to "a.com"]?.proxyId)
    }

    @Test
    fun `what was chosen meanwhile is left alone`() = runBlocking {
        TimedRules.allow("a.com", APP, HOUR)
        put(APP, "a.com", Status.BLOCK)
        TimedRules.sweep(System.currentTimeMillis() + HOUR + 1)
        assertEquals(Status.BLOCK, status("a.com"))
        assertTrue(TimedRules.current(0).isEmpty())
    }

    @Test
    fun `a swap ends what is no longer let through and touches no other app`() = runBlocking {
        put(APP, "b.com", Status.BLOCK)
        TimedRules.allow("a.com", OTHER, HOUR)
        TimedRules.swap(APP, emptyList(), listOf("a.com", "b.com", "c.com"), HOUR)
        TimedRules.swap(APP, listOf("a.com", "b.com", "c.com"), listOf("c.com"), HOUR)
        assertEquals(null, status("a.com"))
        assertEquals(Status.BLOCK, status("b.com"))
        assertEquals(Status.TRUST, status("c.com"))
        assertEquals(Status.TRUST, status("a.com", OTHER))
        assertEquals(setOf(APP to "c.com", OTHER to "a.com"), TimedRules.current().map { it.uid to it.domain }.toSet())

        TimedRules.swap(APP, listOf("c.com"), emptyList(), HOUR)
        assertEquals(null, status("c.com"))
        assertEquals(1, waiting().size)
    }

    companion object {
        private const val APP = 10123
        private const val OTHER = 10124
        private const val HOUR = 60 * 60 * 1000L
    }
}
