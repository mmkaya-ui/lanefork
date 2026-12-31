// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.wireguard

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.celzero.bravedns.ui.compose.simple.MainButton
import java.util.Locale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R

@Composable private fun WgEditorPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (LocalDensity.current.fontScale >= 1.2f) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { first(Modifier); second(Modifier) }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { first(Modifier.weight(.6f)); second(Modifier.weight(.4f)) }
}

@Composable private fun EditorTitle(title: WgControlState) {
    if (title.isVisible) Text(title.text.toString(), Modifier.padding(vertical = 8.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium)
}

@Composable private fun EditorButtons(leave: WgControlState, save: WgControlState) {
    fun WgControlState.say() = text.toString().lowercase(Locale.getDefault()).replaceFirstChar(Char::titlecase)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (leave.isVisible) TextButton({ leave.performClick() }, Modifier.weight(1f), leave.isEnabled) { Text(leave.say(), style = MaterialTheme.typography.titleMedium) }
        if (save.isVisible) MainButton(save.say(), modifier = Modifier.weight(1f), enabled = save.isEnabled) { save.performClick() }
    }
}

@Composable fun WgEditorContent(b: WgEditorState) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorTitle(b.interfaceTitle)
            WgField(b.interfaceNameText, b.interfaceNameLayout.hint)
            WgField(b.privateKeyText, b.privateKeyTextLayout.hint, keyboard = KeyboardType.Password, trailing = {
                IconButton({ b.privateKeyTextLayout.onEndIconClick?.invoke() }) { Icon(painterResource(R.drawable.ic_refresh_white), stringResource(R.string.wg_compose_generate_key), tint = com.celzero.bravedns.ui.compose.themeColor(R.attr.colorOnSurfaceVariant)) }
            })
            Box {
                WgField(b.publicKeyText, b.publicKeyLabelLayout.hint, expandedHint = false, readOnly = true, maxLines = 1)
                Box(Modifier.matchParentSize().clickable { b.publicKeyText.performClick() })
            }
            WgEditorPair({ WgField(b.addressesLabelText, b.addressesLabelLayout.hint, it) }, { WgField(b.listenPortText, b.listenPortLabelLayout.hint, it, expandedHint = false, textAlign = androidx.compose.ui.text.style.TextAlign.Center, keyboard = KeyboardType.Number) })
            WgEditorPair({ WgField(b.dnsServersText, b.dnsServersLabelLayout.hint, it, expandedHint = false) }, { WgField(b.mtuText, b.mtuLabelLayout.hint, it, expandedHint = false, textAlign = androidx.compose.ui.text.style.TextAlign.Center, keyboard = KeyboardType.Number) })
            WgText(b.amzProps)
            EditorButtons(b.dismissBtn, b.saveTunnel)
        }
    }
}

@Composable fun WgPeerContent(b: WgPeerState) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorTitle(b.peerTitle)
            WgField(b.peerPublicKey, b.publicKeyLabelLayout.hint)
            WgField(b.peerPresharedKey, b.preSharedKeyLabelLayout.hint, expandedHint = false, keyboard = KeyboardType.Password)
            WgField(b.peerPersistentKeepAlive, b.persistentKeepaliveLabelLayout.hint, expandedHint = false, keyboard = KeyboardType.Number)
            WgText(b.keepAliveHint)
            WgField(b.peerEndpoint, b.endpointLabelLayout.hint, keyboard = KeyboardType.Uri)
            WgField(b.peerAllowedIps, b.allowedIpsLabelLayout.hint, maxLines = 12)
            EditorButtons(b.customDialogDismissButton, b.customDialogOkButton)
            if (b.customDialogOkProgress.isVisible) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(24.dp))
        }
    }
}
