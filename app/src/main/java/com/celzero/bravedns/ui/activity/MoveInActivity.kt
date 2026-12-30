/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import com.celzero.bravedns.backup.RestoreAgent
import com.celzero.bravedns.ui.bottomsheet.BackupRestoreBottomSheet
import com.celzero.bravedns.ui.compose.simple.MoveInActions
import com.celzero.bravedns.ui.compose.simple.MoveInContent

/** Brings the rules, apps and VPNs of Rethink over, through a backup that Rethink makes. */
class MoveInActivity : PlainActivity(), MoveInActions {
    @Composable
    override fun Content() = MoveInContent(rethink(this) != null, this)

    override fun openRethink() {
        rethink(this)?.let(::startActivity)
    }

    override fun chooseFile() {
        if (supportFragmentManager.isStateSaved) return
        BackupRestoreBottomSheet.forRestore().show(supportFragmentManager, "move_in")
    }

    companion object {
        fun rethink(context: Context): Intent? =
            context.packageManager.getLaunchIntentForPackage(RestoreAgent.RETHINK)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
