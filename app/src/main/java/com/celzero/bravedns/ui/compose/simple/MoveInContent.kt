/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R

interface MoveInActions {
    fun openRethink()
    fun chooseFile()
}

/** From Rethink to here in three steps. [hasRethink]: it is on this phone, so it can be opened. */
@Composable
fun MoveInContent(hasRethink: Boolean, act: MoveInActions) {
    PlainScreen(R.string.mk_rethink_title) {
        Quiet(stringResource(R.string.mk_rethink_about))
        Step(R.string.mk_rethink_1, R.string.mk_rethink_1_about)
        if (hasRethink) {
            FilledTonalButton(act::openRethink, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("move_open")) { Text(stringResource(R.string.mk_rethink_open)) }
        }
        Step(R.string.mk_rethink_2, R.string.mk_rethink_2_about)
        Button(act::chooseFile, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("move_file")) { Text(stringResource(R.string.mk_rethink_file)) }
        Step(R.string.mk_rethink_3, R.string.mk_rethink_3_about)
        Quiet(stringResource(R.string.mk_rethink_not), Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Step(@StringRes title: Int, @StringRes about: Int) {
    Text(stringResource(title), Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Text(stringResource(about), style = MaterialTheme.typography.bodyLarge)
}
