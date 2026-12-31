// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.wireguard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import com.celzero.bravedns.ui.compose.chrome.homeNavigationClearance
import com.celzero.bravedns.ui.compose.chrome.pageInsets
import com.celzero.bravedns.ui.compose.simple.ConnectedChoice
import com.celzero.bravedns.ui.compose.simple.Group
import com.celzero.bravedns.ui.compose.simple.MenuRow
import com.celzero.bravedns.ui.compose.simple.Moves
import com.celzero.bravedns.ui.compose.simple.PageTitle
import com.celzero.bravedns.ui.compose.simple.Paint
import com.celzero.bravedns.ui.compose.simple.mainGround
import com.celzero.bravedns.ui.compose.simple.onMainGround
import com.celzero.bravedns.ui.compose.simple.EmptyNote
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    val open = b.createFab.isVisible
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().pageInsets()) {
            PageTitle(stringResource(R.string.nav_vpns)) { AddButton(open) { b.wgAddFab.performClick() } }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // behind the choices nothing can be reached, by a finger or by a screen reader
                Column(Modifier.fillMaxSize().then(if (open) Modifier.clearAndSetSemantics { } else Modifier)) {
                    if (b.oneWgToggleBtn.isVisible) ConnectedChoice(listOf(b.oneWgToggleBtn.text.toString(), b.wgGeneralToggleBtn.text.toString()), if (b.wgGeneralInterfaceList.isVisible) 1 else 0,
                        Modifier.padding(horizontal = 16.dp)) { (if (it == 0) b.oneWgToggleBtn else b.wgGeneralToggleBtn).performClick() }
                    if (b.wgWireguardDisclaimer.text.isNotBlank()) WgText(b.wgWireguardDisclaimer, Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
                    if (b.wgGeneralInterfaceList.isVisible) b.wgGeneralInterfaceList.adapter?.Content(Modifier.weight(1f))
                    if (b.oneWgInterfaceList.isVisible) b.oneWgInterfaceList.adapter?.Content(Modifier.weight(1f))
                }
                if (b.wgEmptyView.isVisible && !open) EmptyNote(LaneIcons.Lines, b.wgNoConfigText.text.toString(), Modifier.align(Alignment.Center))
                // the list steps back while the choices are open, and a tap on it closes them
                if (open) {
                    val closes = Modifier.pointerInput(b) { detectTapGestures { b.wgAddFab.performClick() } }
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f)).then(closes))
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).then(closes).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = homeNavigationClearance(24.dp, 16.dp))) { Choices(b) }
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

/** All ways to a new VPN, the easiest first. */
@Composable private fun Choices(b: WgMainState) {
    Group {
        Choice(b.providerFab, rememberVectorPainter(LaneIcons.Globe), Paint.BlueTile)
        Choice(b.importFab, rememberVectorPainter(LaneIcons.Pack), Paint.TealTile)
        Choice(b.qrCodeFab, painterResource(R.drawable.ic_qr_code_scanner), Paint.OrangeTile)
        Choice(b.pasteFab, rememberVectorPainter(LaneIcons.Rules), Paint.AmberTile)
        Choice(b.createFab, rememberVectorPainter(LaneIcons.Plus), Paint.GreyTile)
    }
    Spacer(Modifier.height(12.dp))
    Group {
        Choice(b.shareFab, rememberVectorPainter(LaneIcons.Outside), Paint.BlueTile)
        Choice(b.deleteAllFab, rememberVectorPainter(LaneIcons.Block), Paint.RedTile)
    }
}

@Composable private fun Choice(node: WgControlState, icon: Painter, tile: Color) {
    if (node.isVisible) MenuRow(node.text.toString(), null, icon, tile = tile, help = false) { node.performClick() }
}

/** Opens the choices, and turns into a cross that closes them. */
@Composable private fun AddButton(open: Boolean, onClick: () -> Unit) {
    val turn by animateFloatAsState(if (open) 45f else 0f, Moves.quick(), label = "add")
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(20.dp)).background(mainGround()).clickable(role = Role.Button, onClick = onClick).testTag("wg_add_fab"), Alignment.Center) {
        Icon(LaneIcons.Plus, stringResource(if (open) R.string.lbl_cancel else R.string.lbl_create), Modifier.size(28.dp).graphicsLayer { rotationZ = turn }, tint = onMainGround())
    }
}
