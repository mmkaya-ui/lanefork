/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.backup.BackupHelper
import com.celzero.bravedns.service.EarlierDays
import com.celzero.bravedns.service.EarlierDays.Now
import com.celzero.bravedns.ui.compose.themeColor

interface EarlierActions {
    fun goBack(id: String)
    fun saveNow()
    fun keep(on: Boolean)
}

/** [days] is null until they were read. */
@Composable
fun EarlierContent(days: List<EarlierDays.Day>?, state: EarlierDays.State, keep: Boolean, act: EarlierActions) {
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    PlainScreen(R.string.mk_days_title) {
        Quiet(stringResource(R.string.mk_days_about))
        if (state.now != Now.IDLE) {
            Row(Modifier.padding(vertical = 8.dp).testTag("days_busy"), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(stringResource(if (state.now == Now.SAVING) R.string.mk_days_saving else R.string.mk_days_going), style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (state.problem != null) {
            Text(stringResource(R.string.mk_days_failed) + " " + stringResource(if (state.problem == BackupHelper.ERR_PASSWORD) R.string.mk_days_locked else BackupHelper.resolveRestoreErrorMessageRes(state.problem)),
                Modifier.testTag("days_problem"), color = themeColor(R.attr.accentBad), style = MaterialTheme.typography.bodyLarge)
        }
        val idle = state.now == Now.IDLE
        if (keep && days?.isEmpty() == true) Quiet(stringResource(R.string.mk_days_none), Modifier.testTag("days_none"))
        if (!days.isNullOrEmpty()) Group {
            days.forEach { d ->
                PlainCard(Modifier.testTag("day_${d.id}"), { if (idle) asked = d.id }) {
                    RowParts(if (d.undo) LaneIcons.Back else LaneIcons.Days, { Chevron() }) {
                        Text(whenOf(d), style = MaterialTheme.typography.titleMedium)
                        if (d.undo) Quiet(stringResource(R.string.mk_days_undo))
                        if (d.said != null) Quiet(d.said)
                    }
                }
            }
        }
        if (keep) {
            SideButton(stringResource(R.string.mk_days_save), modifier = Modifier.testTag("days_save"), enabled = idle, onClick = act::saveNow)
        }
        PlainCard {
            Row(Modifier.fillMaxWidth().toggleable(keep, idle, Role.Switch, onValueChange = act::keep).testTag("days_keep"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.mk_days_keep), style = MaterialTheme.typography.titleMedium)
                    Quiet(stringResource(R.string.mk_days_keep_about))
                }
                Switch(keep, null)
            }
        }
    }
    val day = days?.find { it.id == asked } ?: return
    AlertDialog(
        onDismissRequest = { asked = null },
        title = { Text(stringResource(R.string.mk_days_ask)) },
        text = { Text(whenOf(day) + "\n\n" + stringResource(R.string.mk_days_ask_about)) },
        confirmButton = { TextButton({ asked = null; act.goBack(day.id) }, Modifier.testTag("days_go")) { Text(stringResource(R.string.mk_days_go)) } },
        dismissButton = { TextButton({ asked = null }) { Text(stringResource(R.string.lbl_cancel)) } }
    )
}

@Composable
private fun whenOf(d: EarlierDays.Day): String =
    DateUtils.getRelativeDateTimeString(LocalContext.current, d.at, DateUtils.DAY_IN_MILLIS, 2 * DateUtils.DAY_IN_MILLIS, 0).toString()
