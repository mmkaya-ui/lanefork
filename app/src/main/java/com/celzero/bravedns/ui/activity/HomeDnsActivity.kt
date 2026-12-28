/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.ui.BaseActivity
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.dns.HomeDnsContent
import com.celzero.bravedns.ui.compose.dns.HomeDnsTest
import com.celzero.bravedns.util.SsidPermissionManager
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.isAtleastQ
import com.celzero.bravedns.util.handleFrostEffectIfNeeded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/** Sets up the DNS server at home, see [HomeDns]. */
class HomeDnsActivity : BaseActivity() {
    private val persistentState by inject<PersistentState>()
    private var saved by mutableStateOf(HomeDns.Settings())
    private var router by mutableStateOf<String?>(null)
    private var test by mutableStateOf<HomeDnsTest?>(null)
    private var needsLocation by mutableStateOf(false)
    private var afterPermission: (() -> Unit)? = null

    private val localNetwork =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val next = afterPermission
            afterPermission = null
            if (granted) next?.invoke()
            else Utilities.showToastUiCentered(this, getString(R.string.home_dns_no_permission), Toast.LENGTH_LONG)
        }

    private fun Context.isDarkThemeOn(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Themes.getCurrentTheme(isDarkThemeOn(), persistentState.theme), true)
        super.onCreate(savedInstanceState)
        handleFrostEffectIfNeeded(persistentState.theme)
        if (isAtleastQ()) {
            WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightNavigationBars =
                Themes.isActivityLightTheme(isDarkThemeOn(), persistentState.theme)
            window.isNavigationBarContrastEnforced = false
        }
        saved = HomeDns.read(persistentState)
        router = HomeDns.findRouter(this)
        val vpns = WireguardManager.getAllMappings().map { it.id to it.name }
        setContent {
            RethinkTheme {
                HomeDnsContent(saved, router, vpns, test, needsLocation, ::runTest, ::save, ::askLocation)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        needsLocation = !SsidPermissionManager.hasRequiredPermissions(this)
    }

    private fun save(s: HomeDns.Settings) {
        // turning it off must never depend on a permission
        if (s.enabled) withLocalNetwork { store(s) } else store(s)
    }

    private fun store(s: HomeDns.Settings) {
        persistentState.homeDns = HomeDns.write(s)
        saved = s
        Utilities.showToastUiCentered(this, getString(if (s.enabled) R.string.home_dns_saved_on else R.string.home_dns_saved_off), Toast.LENGTH_SHORT)
    }

    private fun runTest(server: String) = withLocalNetwork {
        test = HomeDnsTest.Running
        lifecycleScope.launch {
            val ms = withContext(Dispatchers.IO) { HomeDns.test(this@HomeDnsActivity, server) }
            test = if (ms == null) HomeDnsTest.Silent else HomeDnsTest.Answered(ms)
        }
    }

    /** From Android 17 on, an app has to ask before it may talk to devices at home. */
    private fun withLocalNetwork(next: () -> Unit) {
        val allowed =
            !Utilities.isAtleast37() ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
        if (allowed) return next()
        afterPermission = next
        localNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    // the system shows these one after the other: first location at all, then also in the background
    private fun askLocation() {
        if (!SsidPermissionManager.hasForegroundPermissions(this)) SsidPermissionManager.requestSsidPermissions(this)
        else SsidPermissionManager.requestBackgroundLocationPermission(this)
    }
}
