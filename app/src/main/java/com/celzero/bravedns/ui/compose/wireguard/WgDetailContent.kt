// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.celzero.bravedns.ui.compose.wireguard

import java.util.Locale
import com.celzero.bravedns.ui.compose.controls.*

import com.celzero.bravedns.ui.compose.fields.OriginalFieldStyle
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.celzero.bravedns.ui.compose.simple.Chevron
import com.celzero.bravedns.ui.compose.simple.Group
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.MainButton
import com.celzero.bravedns.ui.compose.simple.MenuRow
import com.celzero.bravedns.ui.compose.simple.SideButton
import com.celzero.bravedns.ui.compose.themeColor
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.help.HelpIcon

@Composable private fun WgSetting(sourceId: String, row: WgControlState, title: WgControlState, description: String, check: WgControlState) {
    if (!row.isVisible) return
    Row(Modifier.fillMaxWidth().clickable(enabled = row.isEnabled && row.isClickable) { row.performClick() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { WgText(title); WgSourceText(description, "activity_wg_detail:" + when (sourceId) {
            "lockdown_check" -> "anonymous_56"; "catch_all_check" -> "anonymous_61"
            "use_mobile_check" -> "anonymous_70"; else -> "ssid_desc_tv"
        }) }
        HelpIcon(when (sourceId) {
            "lockdown_check" -> R.string.firewall_rule_global_lockdown; "catch_all_check" -> R.string.catch_all_wg_dialog_title
            "use_mobile_check" -> R.string.wg_setting_use_on_mobile; else -> R.string.wg_setting_ssid_title
        })
        WgCheck(check, title.text.toString(), switch = true, compoundSource = "activity_wg_detail:$sourceId")
    }
}

@Composable private fun WgDetailAction(node: WgControlState, icon: Int, label: String, marked: Boolean = false) {
    if (!node.isVisible) return
    MenuRow(label, null, painterResource(icon), Modifier.alpha(node.alpha), help = false,
        end = { if (marked) Badge(Modifier.padding(end = 8.dp)); Chevron() },
        onClick = if (node.isEnabled && node.isClickable) ({ node.performClick() }) else null)
}

@Composable private fun WgClientShimmer() {
    val transition = rememberInfiniteTransition(label = "client_info_loading")
    val alpha by transition.animateFloat(.35f, .75f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "client_info_alpha")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(110.dp, 220.dp, 160.dp).forEach { width -> Box(Modifier.widthIn(max = width).fillMaxWidth().height(10.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))) }
    }
}

@Composable fun WgDetailContent(b: WgDetailState) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp).padding(bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WgCard(b.interfaceDetailCard, contentPadding = PaddingValues(16.dp), outlined = false) {
                    VpnName(b.line, b.interfaceFlagText, b.configNameText, b.configIdText, large = true)
                    VpnStatus(b.interfaceDetailCard, b.statusText)
                    Fact(b.publicKeyLabel, b.publicKeyText)
                    Fact(b.addressesLabel, b.addressesText)
                    Fact(b.dnsServersLabel, b.dnsServersText)
                    Fact(b.dnsSearchDomainsLabel, b.dnsSearchDomainsText)
                    Fact(b.listenPortLabel, b.listenPortText)
                    Fact(b.mtuLabel, b.mtuText)
                    if (b.rowClientInfo.isVisible) {
                        if (b.shimmerClientInfo.isVisible) WgClientShimmer()
                        Fact(b.labelClientInfo, b.valueIpv4)
                        WgText(b.valueIpv6)
                    }
                    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        if (b.editBtn.isVisible) SideButton(b.editBtn.text.toString().lowercase(Locale.getDefault()).replaceFirstChar(Char::titlecase), modifier = Modifier.weight(1f), enabled = b.editBtn.isEnabled) { b.editBtn.performClick() }
                        if (b.deleteBtn.isVisible) TextButton({ b.deleteBtn.performClick() }, Modifier.weight(1f), b.deleteBtn.isEnabled) {
                            Text(b.deleteBtn.text.toString().lowercase(Locale.getDefault()).replaceFirstChar(Char::titlecase), color = themeColor(R.attr.accentBad), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                b.onChangeServer?.let { change -> MainButton(stringResource(R.string.srv_change), modifier = Modifier.padding(horizontal = 8.dp).testTag("change_server"), onClick = change) }
                b.onExport?.let { export -> SideButton(stringResource(R.string.mk_export_title), LaneIcons.Phone, Modifier.padding(horizontal = 8.dp).testTag("export"), onClick = export) }
                if (b.actionsCard.isVisible) Group(Modifier.padding(horizontal = 8.dp)) {
                    WgDetailAction(b.applicationsBtnX, R.drawable.ic_app_info_accent, b.appsLabel.text.toString())
                    WgDetailAction(b.hopBtnX, R.drawable.ic_network_tunnel, b.hopLabel.text.toString(), b.hopBadge.isVisible)
                    WgDetailAction(b.logsBtnX, R.drawable.ic_logs, stringResource(R.string.lbl_logs).replaceFirstChar(Char::titlecase))
                }
                WgCard(b.otherSettingsCard, contentPadding = PaddingValues(16.dp)) {
                    WgText(b.wgHeaderTv)
                    WgSetting("lockdown_check", b.lockdownRl, b.lockdownTitleTv, stringResource(R.string.lockdown_wg_dialog_desc), b.lockdownCheck)
                    WgSetting("catch_all_check", b.catchAllRl, b.catchAllTitleTv, stringResource(R.string.catch_all_wg_dialog_desc), b.catchAllCheck)
                    WgText(b.oneWgInfoTv)
                }
                WgCard(b.mobileSsidSettingsCard, contentPadding = PaddingValues(16.dp)) {
                    WgText(b.msWgHeaderTv)
                    if (b.msWgTaskerManagedTv.isVisible) WgText(b.msWgTaskerManagedTv, Modifier.padding(top = 4.dp))
                    WgSetting("use_mobile_check", b.useMobileRl, b.useMobileTitleTv, stringResource(R.string.wg_setting_use_on_mobile_desc), b.useMobileCheck)
                    if (BuildConfig.WIFI_NAMES) {
                        WgSetting("ssid_check", b.ssidFilterRl, b.ssidTitleTv, b.ssidDescTv.text.toString(), b.ssidCheck)
                        if (b.ssidEditGroup.isVisible) Row {
                            WgField(b.ssidEditText, stringResource(R.string.lbl_ssid), Modifier.weight(1f), fieldStyle = OriginalFieldStyle.WgInlineSsid)
                            WgIcon(b.ssidOkBtn, stringResource(R.string.lbl_save))
                        }
                        if (b.ssidDisplayGroup.isVisible) Row(verticalAlignment = Alignment.CenterVertically) {
                            WgText(b.ssidValueTv, Modifier.weight(1f)); WgIcon(b.ssidEditBtn, stringResource(R.string.rt_edit_dialog_positive))
                        }
                        if (b.ssidPermissionErrorLayout.isVisible) { WgText(b.ssidPermissionErrorText); WgAction(b.ssidPermissionErrorAction, source = "activity_wg_detail:ssid_permission_error_action") }
                        if (b.ssidLocationErrorLayout.isVisible) { WgText(b.ssidLocationErrorText); WgAction(b.ssidLocationErrorAction, source = "activity_wg_detail:ssid_location_error_action") }
                    }
                }
                b.peersList.adapter?.Content(Modifier.fillMaxWidth())
            }
            ExtendedFloatingActionButton(onClick = { b.addPeerFab.performClick() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                icon = { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(24.dp), tint = Color.Unspecified) },
                text = { Text(b.addPeerFab.text.toString()) })
        }
    }
}
