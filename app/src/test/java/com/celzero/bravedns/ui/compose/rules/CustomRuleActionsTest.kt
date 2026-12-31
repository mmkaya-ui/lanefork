/*
 * Copyright 2026 mmkaya-ui
 *
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.rules

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.R
import com.celzero.bravedns.service.DomainRulesManager.DomainType
import com.celzero.bravedns.service.DomainRulesManager.Status
import com.celzero.bravedns.service.IpRulesManager.IpRuleStatus
import com.celzero.bravedns.ui.activity.CustomRulesActivity
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import inet.ipaddr.IPAddressString
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The window for a new rule closes once the rule is saved, and stays with its text when something is wrong with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CustomRuleActionsTest {
    private val state = RulesPageState().apply { openEditor() }
    private val port = mockk<CustomRulePort>(relaxed = true) { every { normalize(any()) } answers { firstArg() } }
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private fun actions(domain: Boolean) = CustomRuleActions(
        ApplicationProvider.getApplicationContext(), owner, mockk(relaxed = true), domain, UID_EVERYBODY,
        CustomRulesActivity.RULES.APP_SPECIFIC_RULES, state, port, Dispatchers.Unconfined, Dispatchers.Unconfined
    )

    @Test
    fun `a saved website closes the window`() {
        state.input = "ads.example.com"
        actions(domain = true).submit(block = true)
        coVerify(exactly = 1) { port.addDomain("ads.example.com", Status.BLOCK, DomainType.DOMAIN, UID_EVERYBODY) }
        assertFalse(state.editorOpen)
        assertEquals("", state.input)
    }

    @Test
    fun `a website that is none stays in the window with the reason`() {
        state.input = "not a website"
        actions(domain = true).submit(block = true)
        coVerify(exactly = 0) { port.addDomain(any(), any(), any(), any()) }
        assertTrue(state.editorOpen)
        assertEquals("not a website", state.input)
        assertEquals(R.string.cd_dialog_error_invalid_domain, state.error)
    }

    @Test
    fun `a saved address closes the window, a wrong one does not`() {
        val ip = IPAddressString("203.0.113.7").address
        every { port.parseIp("203.0.113.7") } returns Pair(ip, 0)
        every { port.parseIp("203") } returns Pair(null, 0)
        every { port.isCidrEnforceable(any()) } returns true
        state.input = "203"
        actions(domain = false).submit(block = true)
        assertTrue(state.editorOpen)
        assertEquals(R.string.ci_dialog_error_invalid_ip, state.error)

        state.input = "203.0.113.7"
        actions(domain = false).submit(block = true)
        coVerify(exactly = 1) { port.addIp(UID_EVERYBODY, ip, 0, IpRuleStatus.BLOCK) }
        assertFalse(state.editorOpen)
        assertEquals(null, state.error)
    }
}
