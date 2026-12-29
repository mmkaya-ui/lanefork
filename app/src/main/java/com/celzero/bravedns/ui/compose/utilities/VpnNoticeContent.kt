/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.utilities

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R

/** The buttons stay in view, however large the text is. */
@Composable
fun VpnNoticeContent(onAgree: () -> Unit, onLater: () -> Unit, onPrivacy: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 20.dp).testTag("notice")) {
                Text(stringResource(R.string.vpn_notice_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Part(R.string.vpn_notice_why_title, R.string.vpn_notice_why)
                Part(R.string.vpn_notice_shared_title, R.string.vpn_notice_shared)
                Part(R.string.vpn_notice_kept_title, R.string.vpn_notice_kept)
                TextButton(onPrivacy, Modifier.padding(top = 8.dp).testTag("notice_privacy"), contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.vpn_notice_privacy))
                }
            }
            Button(onAgree, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("notice_agree")) { Text(stringResource(R.string.vpn_notice_agree)) }
            TextButton(onLater, Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(bottom = 8.dp).testTag("notice_later")) {
                Text(stringResource(R.string.vpn_notice_later))
            }
        }
    }
}

@Composable
private fun Part(title: Int, text: Int) {
    Text(stringResource(title), Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(text), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
}
