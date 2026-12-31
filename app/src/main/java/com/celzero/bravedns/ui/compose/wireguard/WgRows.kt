// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.celzero.bravedns.ui.compose.wireguard

import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow

import com.celzero.bravedns.ui.compose.controls.*

import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.lines.LineDot

@Composable private fun WgChips(group: WgControlState, source: String, vararg nodes: WgControlState) {
    if (!group.isVisible) return
    val ids = if (source == "list_item_wg_hop") listOf("chip_ipv4", "chip_ipv6", "chip_split_tunnel", "chip_amnezia", "chip_hop_src", "chip_hopping", "chip_properties")
        else listOf("protocol_info_chip_ipv4", "protocol_info_chip_ipv6", "chip_split_tunnel", "chip_amnezia", "chip_hop_src", "chip_hopping", "chip_properties")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        nodes.forEachIndexed { index, node -> if (node.isVisible) {
            com.celzero.bravedns.ui.compose.controls.OriginalLabel("$source:${ids[index]}", Modifier.alpha(node.alpha),
                selected = node.isChecked, contentColor = node.textColor?.let(::Color),
                containerColor = node.backgroundColor?.let(::Color), backgroundTint = node.backgroundTintList) {
                Text(wgAnnotatedText(node.text))
            }
        } }
    }
}

/** The colour of its line, its flag and its name. The number is the one the logs use. */
@Composable internal fun VpnName(line: String?, flag: WgControlState, name: WgControlState, id: WgControlState, large: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        line?.let { LineDot(it, Modifier.padding(end = 10.dp)) }
        if (flag.isVisible && flag.text.isNotBlank()) Text(flag.text.toString(), Modifier.padding(end = 6.dp), style = MaterialTheme.typography.titleMedium)
        Text(name.text.toString(), Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface, style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium)
        Text(id.text.toString(), Modifier.padding(start = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

/** How the VPN is, in the colour that its card used to have as an outline. */
@Composable internal fun VpnStatus(card: WgControlState, status: WgControlState) {
    if (!status.isVisible) return
    Text(status.text.toString(), Modifier.padding(top = 2.dp),
        color = if (card.strokeWidth > 0) Color(card.strokeColor) else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** One thing to know: what it is, small, and what it says. */
@Composable internal fun Fact(label: WgControlState, value: WgControlState) {
    if (!value.isVisible) return
    Column(Modifier.padding(top = 12.dp)) {
        if (label.isVisible) Text(label.text.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        WgText(value)
    }
}

@Composable fun WgConfigRow(b: WgConfigRowState) {
    WgCard(b.interfaceDetailCard, contentPadding = PaddingValues(16.dp), outlined = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                VpnName(b.line, b.interfaceFlagText, b.interfaceNameText, b.interfaceIdText)
                VpnStatus(b.interfaceDetailCard, b.interfaceStatus)
            }
            WgCheck(b.interfaceSwitch, b.interfaceNameText.text.toString(), switch = true, compoundSource = "list_item_wg_general_interface:interface_switch")
        }
        WgChips(b.protocolInfoChipGroup, "list_item_wg_general_interface", b.protocolInfoChipIpv4, b.protocolInfoChipIpv6, b.chipSplitTunnel, b.chipAmnezia, b.chipHopSrc, b.chipHopping, b.chipProperties)
        VpnTraffic(b.interfaceAppsCount, b.interfaceActiveLayout, b.interfaceActiveUptime, b.interfaceActiveRxTx)
    }
}

@Composable private fun VpnTraffic(apps: WgControlState, active: WgControlState, since: WgControlState, amount: WgControlState) {
    Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
        WgText(apps)
        if (active.isVisible) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WgText(since, Modifier.weight(1f))
            WgText(amount)
        }
    }
}

@Composable fun WgOneConfigRow(b: WgOneConfigRowState) {
    WgCard(b.interfaceDetailCard, contentPadding = PaddingValues(16.dp), outlined = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                VpnName(b.line, b.interfaceFlagText, b.interfaceNameText, b.interfaceIdText)
                VpnStatus(b.interfaceDetailCard, b.interfaceStatus)
            }
            WgCheck(b.oneWgCheck, b.interfaceNameText.text.toString(), compoundSource = "list_item_wg_one_interface:one_wg_check")
        }
        WgChips(b.protocolInfoChipGroup, "list_item_wg_one_interface", b.protocolInfoChipIpv4, b.protocolInfoChipIpv6, b.chipSplitTunnel)
        VpnTraffic(b.interfaceAppsCount, b.interfaceActiveLayout, b.interfaceActiveUptime, b.interfaceActiveRxTx)
    }
}

@Composable fun WgAppRow(b: WgAppRowState) {
    WgCard(b.wgIncludeCard, Modifier.padding(horizontal = 6.dp),
        contentPadding = PaddingValues(start = 10.dp, top = 10.dp, end = 6.dp, bottom = 10.dp)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WgIcon(b.wgIncludeAppListApkIconIv)
            Column(Modifier.weight(1f)) { WgText(b.wgIncludeAppListApkLabelTv); WgText(b.wgIncludeAppAppDescTv) }
            WgCheck(b.wgIncludeAppListCheckbox, b.wgIncludeAppListApkLabelTv.text.toString(), compoundSource = "list_item_wg_include_apps:wg_include_app_list_checkbox")
        }
    }
}

@Composable fun WgHopRow(b: WgHopRowState) {
    WgCard(b.wgHopListCard, contentPadding = PaddingValues(start = 5.dp, top = 7.dp, bottom = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WgText(b.wgHopListNameTv); WgText(b.wgHopListDescTv)
                WgChips(b.chipGroup, "list_item_wg_hop", b.chipIpv4, b.chipIpv6, b.chipSplitTunnel, b.chipAmnezia, b.chipHopSrc, b.chipHopping, b.chipProperties)
            }
            WgCheck(b.wgHopListCheckbox, b.wgHopListNameTv.text.toString(), compoundSource = "list_item_wg_hop:wg_hop_list_checkbox")
        }
    }
    WgProgress(b.wgHopListProgress, Modifier.fillMaxWidth().padding(horizontal = 10.dp))
}

@Composable fun WgPeerRow(b: WgPeerRowState) {
    WgCard(contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.peerTitle.text.toString(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            WgIcon(b.peerEdit, stringResource(R.string.rt_edit_dialog_positive))
            WgIcon(b.peerDelete, stringResource(R.string.lbl_delete))
        }
        Fact(b.publicKeyLabel, b.publicKeyText)
        Fact(b.preSharedKeyLabel, b.preSharedKeyText)
        Fact(b.allowedIpsLabel, b.allowedIpsText)
        Fact(b.endpointLabel, b.endpointText)
        Fact(b.persistentKeepaliveLabel, b.persistentKeepaliveText)
    }
}

@Composable fun WgStatsRow(b: WgStatsRowState) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WgIcon(b.ssIcon); WgText(b.ssFlag)
            Column(Modifier.weight(1f)) { WgText(b.ssName); WgText(b.ssDataUsage); WgProgress(b.ssProgress, Modifier.fillMaxWidth().padding(top = 6.dp)) }
            WgText(b.ssCount)
        }
    }
}
