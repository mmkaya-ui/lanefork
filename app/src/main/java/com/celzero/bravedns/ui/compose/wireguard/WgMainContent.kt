// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.wireguard

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.celzero.bravedns.ui.compose.utilities.utilityImage
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R

@Composable fun WgToggle(node: WgControlState, modifier: Modifier = Modifier, source: String, selected: Boolean = node.isChecked) {
    if (!node.isVisible) return
    com.celzero.bravedns.ui.compose.controls.OriginalButton(source, { node.performClick() }, modifier,
        enabled = node.isEnabled && node.isClickable, selected = selected,
        contentColor = node.textColor?.let(::Color), backgroundTint = node.backgroundTintList,
        segmentCount = if (source.startsWith("activity_wireguard_main:")) 2 else 3,
        segmentIndex = when (source.substringAfter(':')) { "one_wg_toggle_btn", "tb_recent_toggle_btn" -> 0; "wg_general_toggle_btn", "tb_daily_toggle_btn" -> 1; else -> 2 }) {
        Text(node.text.toString())
    }
}

@Composable fun WgMainContent(b: WgMainState) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            // behind the choices nothing can be reached, by a finger or by a screen reader
            Column(Modifier.fillMaxSize().then(if (b.createFab.isVisible) Modifier.clearAndSetSemantics { } else Modifier)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy((-1).dp, Alignment.CenterHorizontally)) { WgToggle(b.oneWgToggleBtn, source = "activity_wireguard_main:one_wg_toggle_btn", selected = b.oneWgInterfaceList.isVisible); WgToggle(b.wgGeneralToggleBtn, source = "activity_wireguard_main:wg_general_toggle_btn", selected = b.wgGeneralInterfaceList.isVisible) }
                WgText(b.wgWireguardDisclaimer, Modifier.padding(horizontal = 16.dp))
                if (b.wgGeneralInterfaceList.isVisible) b.wgGeneralInterfaceList.adapter?.Content(Modifier.weight(1f))
                if (b.oneWgInterfaceList.isVisible) b.oneWgInterfaceList.adapter?.Content(Modifier.weight(1f))
            }
            if (b.wgEmptyView.isVisible) Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WgText(b.wgNoConfigText)
                Image(painterResource(R.drawable.illustrations_no_record), null, Modifier.sizeIn(maxWidth = 280.dp, maxHeight = 280.dp))
            }
            // the list steps back while the choices are open, and a tap on it closes them
            val closes = if (b.createFab.isVisible) Modifier.pointerInput(b) { detectTapGestures { b.wgAddFab.performClick() } } else Modifier
            if (b.createFab.isVisible) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f)).then(closes))
            Column(Modifier.align(Alignment.BottomEnd).then(closes).verticalScroll(rememberScrollState(), reverseScrolling = true).padding(16.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(b.deleteAllFab, b.shareFab, b.providerFab, b.pasteFab, b.qrCodeFab, b.importFab, b.createFab).forEach { node ->
                    if (node.isVisible) ExtendedFloatingActionButton(
                        onClick = { node.performClick() },
                        // the button hides its label from screen readers
                        modifier = Modifier.semantics { contentDescription = node.text.toString() },
                        containerColor = if (node === b.deleteAllFab) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (node === b.deleteAllFab) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        icon = {
                            // XML uses transparent ADD tint, which preserves the drawable's own colors.
                            utilityImage(when (node) { b.deleteAllFab -> android.R.drawable.ic_menu_delete; b.qrCodeFab -> R.drawable.ic_qr_code_scanner; b.importFab -> R.drawable.ic_import_conf; b.pasteFab -> R.drawable.ic_copy; b.shareFab -> R.drawable.ic_share; b.providerFab -> R.drawable.ic_vpn; else -> R.drawable.ic_add }, Modifier.size(24.dp))
                        },
                        text = { Text(node.text.toString()) })
                }
                FloatingActionButton({ b.wgAddFab.performClick() }, Modifier.testTag("wg_add_fab")) {
                    Icon(painterResource(R.drawable.ic_fab_without_border), stringResource(R.string.lbl_create), Modifier.size(24.dp))
                }
            }
        }
    }
    if (b.providersOpen) VpnProviderContent(b.provider, { b.provider = it }, { b.onOpenProvider(it) }, { b.onProviderFile() },
        { b.pasteFab.performClick() }, { b.leaveProvider() }, b.switchable, { b.onChangeServer(it) })
    if (b.pasteOpen) AlertDialog(
        onDismissRequest = { b.pasteOpen = false; b.pasteText = "" },
        title = { Text(stringResource(R.string.wg_paste_title)) },
        text = { WgPasteField(b) },
        confirmButton = { TextButton({ b.onPaste(b.pasteText) }, enabled = b.pasteText.isNotBlank()) { Text(stringResource(R.string.lbl_import)) } },
        dismissButton = { TextButton({ b.pasteOpen = false; b.pasteText = "" }) { Text(stringResource(R.string.lbl_cancel)) } })
}

@Composable internal fun WgPasteField(b: WgMainState) {
    OutlinedTextField(b.pasteText, { b.pasteText = it }, Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("wg_paste_text"),
        placeholder = { Text(stringResource(R.string.wg_paste_hint)) }, minLines = 8,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
        // passwords stay out of the keyboard's dictionary, and so must private keys
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false))
}
