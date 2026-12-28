/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.celzero.bravedns.service.UpdateWatch
import com.celzero.bravedns.ui.compose.simple.UpdateWatchContent
import com.celzero.bravedns.util.Constants

/** Which companies apps talk to only since their last update, see [UpdateWatch]. */
class UpdateWatchActivity : PlainActivity() {
    private var report by mutableStateOf<UpdateWatch.Report?>(null)

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (report == null) report = UpdateWatch.read(this@UpdateWatchActivity) }
        UpdateWatchContent(report, persistentState.logsEnabled) { uid ->
            startActivity(Intent(this, AppInfoActivity::class.java).putExtra(Constants.INTENT_UID, uid))
        }
    }
}
