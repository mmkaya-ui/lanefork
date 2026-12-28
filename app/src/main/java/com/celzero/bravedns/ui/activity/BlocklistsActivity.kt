/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celzero.bravedns.service.Blocklists
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.ui.BaseActivity
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.dns.BlocklistActions
import com.celzero.bravedns.ui.compose.dns.BlocklistsContent
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.UIUtils
import com.celzero.bravedns.util.Utilities.isAtleastQ
import com.celzero.bravedns.util.handleFrostEffectIfNeeded
import org.koin.android.ext.android.inject

/** Picks the lists of [Blocklists]. */
class BlocklistsActivity : BaseActivity() {
    private val persistentState by inject<PersistentState>()
    private var updateDays by mutableIntStateOf(0)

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
        updateDays = persistentState.blocklistUpdateDays
        setContent {
            RethinkTheme {
                val state by Blocklists.state.collectAsStateWithLifecycle()
                BlocklistsContent(state, updateDays, actions)
            }
        }
    }

    private val actions =
        object : BlocklistActions {
            override fun turnOn(id: String, optimized: Boolean) = Blocklists.enable(id, optimized)

            override fun turnOff(id: String) = Blocklists.disable(id)

            override fun pause(paused: Boolean) = Blocklists.setOn(!paused)

            override fun updateNow() = Blocklists.updateNow()

            override fun updateEvery(days: Int) {
                persistentState.blocklistUpdateDays = days
                updateDays = days
            }

            override fun addOwn(name: String, url: String) = Blocklists.addOwn(name, url)

            override fun check(name: String) = Blocklists.labelsFor(name).split(",").filter { it.isNotEmpty() }.map { it.substringBeforeLast(':') }

            override fun open(page: String) = UIUtils.openUrl(this@BlocklistsActivity, page)
        }
}
