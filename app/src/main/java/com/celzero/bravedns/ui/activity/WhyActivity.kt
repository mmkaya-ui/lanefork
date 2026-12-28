/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.service.TimedRules
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.service.WhyBlocked
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import com.celzero.bravedns.ui.compose.simple.WhyActions
import com.celzero.bravedns.ui.compose.simple.WhyContent
import com.celzero.bravedns.ui.compose.simple.WhyState
import com.celzero.bravedns.ui.compose.simple.keyOf
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.UIUtils
import kotlinx.coroutines.launch

/** What was held back lately and why, see [WhyBlocked]. */
class WhyActivity : PlainActivity(), WhyActions {
    private var state by mutableStateOf(WhyState())
    private var now by mutableStateOf(System.currentTimeMillis())

    @Composable
    override fun Content() {
        WhileVisible { read() }
        WhyContent(state, now, this)
    }

    private suspend fun read() {
        val apps = WhyBlocked.read(LOOK_BACK_MS)
        now = System.currentTimeMillis()
        state = state.copy(loading = false, running = VpnController.isOn(), logsOn = persistentState.logsEnabled, apps = apps, timed = TimedRules.current(now))
    }

    override fun allow(app: WhyBlocked.AppItems, item: WhyBlocked.Item, forHour: Boolean) {
        lifecycleScope.launch {
            WhyBlocked.allow(app.uid, item, forHour)
            state = state.copy(allowed = state.allowed + keyOf(app.uid, item))
            read()
        }
    }

    override fun end(t: TimedRules.Timed) {
        lifecycleScope.launch {
            TimedRules.end(t)
            state = state.copy(allowed = state.allowed - "${t.uid} ${t.domain}")
            read()
        }
    }

    override fun refresh() {
        lifecycleScope.launch { read() }
    }

    override fun openApp(uid: Int) =
        startActivity(Intent(this, AppInfoActivity::class.java).putExtra(Constants.INTENT_UID, uid))

    override fun copy(text: String) {
        UIUtils.clipboardCopy(this, text, getString(R.string.app_name))
    }

    override fun chooseLine(site: String) = startActivity(ShareActivity.forSite(this, site))

    private companion object {
        const val LOOK_BACK_MS = 15 * 60 * 1000L
    }
}
