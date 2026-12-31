/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.service.EventLogger
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.viewmodel.WgConfigViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The list of VPNs has a tab for one VPN that takes everything and one for VPNs that take their own
 * apps. What is switched on in the wrong one sends other apps through the VPN than before.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w380dp-h780dp")
class VpnListTabTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        stopKoin()
        val list = mockk<WgConfigViewModel>(relaxed = true) {
            every { interfaces } returns MutableLiveData()
            every { configCount() } returns MutableLiveData(1)
        }
        val app = mockk<AppConfig>(relaxed = true) { every { getConnectedDnsObservable() } returns MutableLiveData("") }
        startKoin {
            modules(module {
                single { PersistentState(context).apply { theme = Themes.DARK.id } }
                single { app }
                single { mockk<EventLogger>(relaxed = true) }
                viewModel { list }
            })
        }
        mockkObject(WireguardManager, Roads)
        coEvery { WireguardManager.load(any()) } returns 1
        every { WireguardManager.getActiveConfigs() } returns emptyList()
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    private fun vpn(active: Boolean = false, one: Boolean = false, app: Boolean = false) {
        val m = WgConfigFilesImmutable(1, "vpn1", "/none", "", active, false, false, one, false, true, false, "", false)
        every { WireguardManager.getAllMappings() } returns listOf(m)
        every { WireguardManager.isAnyWgActive() } returns active
        every { WireguardManager.oneWireGuardEnabled() } returns (active && one)
        val apps = if (app) listOf(RoadApp(10001, "org.example", "Example")) else emptyList()
        coEvery { Roads.read() } returns RoadMap(true, listOf(Road("wg1", "vpn1", Road.State.OFF, apps = apps)))
    }

    private fun open(test: (ActivityScenario<WgMainActivity>) -> Unit) {
        ActivityScenario.launch<WgMainActivity>(Intent(context, WgMainActivity::class.java)).use(test)
    }

    private fun assertTab(name: String) {
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText(name).assertIsSelected() }.isSuccess }
    }

    @Test
    fun `a vpn that is off but has an app of its own is shown among those with their own apps`() {
        vpn(app = true)
        open { assertTab("Advanced") }
    }

    @Test
    fun `a new vpn starts as the one for everything`() {
        vpn()
        open { assertTab("Simple") }
    }

    @Test
    fun `one that took everything is shown as that also while it is off`() {
        vpn(one = true, app = true)
        open { assertTab("Simple") }
    }

    @Test
    fun `while a vpn runs the tab says how`() {
        vpn(active = true, one = true, app = true)
        open { assertTab("Simple") }
        vpn(active = true)
        open { assertTab("Advanced") }
    }

    @Test
    fun `turning the phone keeps the tab`() {
        vpn()
        open {
            assertTab("Simple")
            compose.onNodeWithText("Advanced").performClick()
            assertTab("Advanced")
            it.recreate()
            assertTab("Advanced")
        }
    }
}
