// Changed for Lanefork in 2026, see NOTICE.
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.celzero.bravedns.ui.compose.appdetails

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import com.celzero.bravedns.ui.compose.simple.BackCircle
import com.celzero.bravedns.ui.compose.simple.BigTitle
import com.celzero.bravedns.ui.compose.lines.LanePicker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.celzero.bravedns.ui.compose.simple.Chevron
import com.celzero.bravedns.ui.compose.simple.Group
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.MenuRow
import com.celzero.bravedns.ui.compose.simple.PlainCard
import com.celzero.bravedns.ui.compose.simple.RowParts
import com.celzero.bravedns.ui.compose.simple.SectionTitle
import com.celzero.bravedns.ui.compose.controls.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.celzero.bravedns.ui.compose.utilities.utilityTextStyle
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.help.HelpIcon
import com.celzero.bravedns.ui.compose.themeColor
import com.celzero.bravedns.ui.compose.wireguard.*
import com.celzero.bravedns.ui.stats.StatsViewMode

enum class AppInsightsSection(val title: Int, val blocked: Boolean = false) {
    ACTIVE_CONNS(R.string.top_active_conns), COUNTRIES(R.string.ssv_most_contacted_countries_heading),
    ASN(R.string.most_contacted_asn), BLOCKED_ASN(R.string.most_blocked_asn,true),
    BLOCKLISTS(R.string.ssv_blocklists_heading,true), DOMAINS(R.string.ssv_most_contacted_domain_heading),
    BLOCKED_DOMAINS(R.string.ssv_most_blocked_domain_heading,true), IPS(R.string.ssv_most_contacted_ips_heading),
    BLOCKED_IPS(R.string.ssv_most_blocked_ips_heading,true)
}
private data class Section(val type:AppInsightsSection,val heading:WgControlState,val rows:AppDetailListState,val more:WgControlState,val insightsMore:WgControlState)
@Composable fun AppDetailsContent(b:AppDetailsState) {
    Surface(color=themeColor(R.attr.background)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(bottom=24.dp).testTag("app_details")) {
            if(b.aadRethinkWarningContainer.isVisible) Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_loopback),null,Modifier.size(56.dp))
                Text(stringResource(R.string.app_info_rethink_warning_title),Modifier.padding(top=24.dp).semantics{heading()},fontSize=18.sp)
                Text(stringResource(R.string.app_info_rethink_warning_desc),Modifier.padding(top=16.dp),fontSize=14.sp,textAlign=TextAlign.Center,lineHeight=20.3.sp)
                OriginalButton("activity_app_details:aad_rethink_warning_proceed", {b.aadRethinkWarningProceed.performClick()}, Modifier.padding(top=32.dp).testTag("app_warning_proceed")) { Text(stringResource(R.string.app_info_rethink_warning_proceed)) }
            }
            if(b.aadAppParentRl.isVisible) {
                val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    BackCircle { back?.onBackPressed() }
                    IconButton({ b.aadAppInfoIcon.performClick() }) { Icon(painterResource(R.drawable.ic_info_white), stringResource(R.string.about_settings_app_info), Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DrawableImage(b.aadAppDetailIcon.drawable, Modifier.size(72.dp))
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        BigTitle(b.aadAppDetailName.text.toString(), size = 32.sp, beside = 128.dp)
                        Text(wgAnnotatedText(b.aadFirewallStatus.text), Modifier.padding(top = 2.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                        Text(b.aadDataUsageStatus.text.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                SelectionContainer { Text(b.aadPkgName.text.toString(), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                b.lane?.let {
                    SectionTitle(stringResource(R.string.app_lane_title))
                    LanePicker(it, Modifier.padding(horizontal = 16.dp), b.onLane)
                }
                Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(stringResource(R.string.ada_firewall_title), Modifier.weight(1f))
                    Chip(stringResource(R.string.lbl_notes), b.aadNotesChip, "aad_notes_chip")
                }
                Group(Modifier.padding(horizontal = 16.dp)) {
                    PlainCard {
                        val rules = listOf(
                            Triple(b.aadAppSettingsBlockWifi,R.string.ada_app_unmetered,R.drawable.ic_firewall_wifi_on_grey),
                            Triple(b.aadAppSettingsBlockMd,R.string.ada_app_metered,R.drawable.ic_firewall_data_on_grey),
                            Triple(b.aadAppSettingsIsolate,R.string.ada_app_isolate,R.drawable.ic_firewall_lockdown_off),
                            Triple(b.aadAppSettingsBypassDnsFirewall,R.string.ada_app_bypass_dns_firewall,R.drawable.ic_firewall_bypass_off),
                            Triple(b.aadAppSettingsBypassUniv,R.string.ada_app_bypass_univ,R.drawable.ic_firewall_bypass_off),
                            Triple(b.aadAppSettingsExclude,R.string.ada_app_exclude,R.drawable.ic_firewall_exclude_off))
                        rules.chunked(3).forEachIndexed { row, values -> Row(Modifier.fillMaxWidth()) {
                            values.forEachIndexed { column, (node, label, defaultIcon) ->
                                Column(Modifier.weight(1f).heightIn(min = 88.dp).clip(MaterialTheme.shapes.medium).alpha(node.alpha).clickable(enabled = node.isEnabled, role = Role.Button) { node.performClick() }
                                    .padding(horizontal = 1.dp, vertical = 12.dp).testTag("app_rule_${row * 3 + column}"), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Image(painterResource(node.imageResource ?: defaultIcon), null, Modifier.size(28.dp))
                                    Text(stringResource(label), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium, letterSpacing = 0.sp, textAlign = TextAlign.Center)
                                }
                            }
                        } }
                    }
                    RuleCount(b.aadIpBlockHeader, b.aadIpBlockCard, R.string.lbl_ip_rules, LaneIcons.Rules)
                    RuleCount(b.aadDomainBlockHeader, b.aadDomainBlockCard, R.string.lbl_domain_rules, LaneIcons.Globe)
                    // the lines above say the same
                    if (b.lane == null) SwitchRow("exclude_proxy_switch", b.excludeProxyRl, b.excludeProxySwitch, R.string.exclude_apps_from_proxy, LaneIcons.Outside, if (b.aadProxyDetails.isVisible) b.aadProxyDetails.text.toString() else "")
                    SwitchRow("exclude_proxy_switch", b.vpnOnlyRl, b.vpnOnlySwitch, R.string.app_vpn_only, LaneIcons.Lock, stringResource(R.string.app_vpn_only_desc))
                    SwitchRow("temp_allow_switch", b.tempAllowRl, b.tempAllowSwitch, R.string.temp_allow_label, LaneIcons.Pause, b.tempAllowDesc.text.toString().ifEmpty { stringResource(R.string.temp_allow_desc) })
                }
                Spacer(Modifier.height(16.dp))
                if(b.aadViewModeToggleGroup.isVisible) Row(Modifier.fillMaxWidth().padding(horizontal=20.dp),horizontalArrangement=Arrangement.End) {
                    ModeButton(b.mode==StatsViewMode.LIST,R.drawable.ic_view_list,R.string.cd_stats_switch_to_list){b.onMode(StatsViewMode.LIST)}
                    ModeButton(b.mode==StatsViewMode.INSIGHTS,R.drawable.ic_view_chart,R.string.cd_stats_switch_to_insights){b.onMode(StatsViewMode.INSIGHTS)}
                }
                val sections=listOf(
                    Section(AppInsightsSection.ACTIVE_CONNS,b.aadActiveConnsRl,b.aadActiveConnsRv,b.aadActiveConnsChip,b.aadIaActiveConnsChip),
                    Section(AppInsightsSection.COUNTRIES,b.aadMostContactedCountriesRl,b.aadMostContactedCountriesRv,b.aadCountriesChip,b.aadIaCountriesChip),
                    Section(AppInsightsSection.ASN,b.aadAsnRl,b.aadAsnRv,b.aadAsnChip,b.aadIaAsnChip),
                    Section(AppInsightsSection.BLOCKED_ASN,b.aadBlockedAsnRl,b.aadBlockedAsnRv,b.aadBlockedAsnChip,b.aadIaBlockedAsnChip),
                    Section(AppInsightsSection.BLOCKLISTS,b.aadBlocklistRl,b.aadBlocklistRv,b.aadBlocklistChip,b.aadIaBlocklistChip),
                    Section(AppInsightsSection.DOMAINS,b.aadMostContactedDomainRl,b.aadMostContactedDomainRv,b.aadDomainsChip,b.aadIaDomainsChip),
                    Section(AppInsightsSection.BLOCKED_DOMAINS,b.aadBlockedDomainsRl,b.aadBlockedDomainsRv,b.aadBlockedDomainsChip,b.aadIaBlockedDomainsChip),
                    Section(AppInsightsSection.IPS,b.aadMostContactedIpsRl,b.aadMostContactedIpsRv,b.aadIpsChip,b.aadIaIpsChip),
                    Section(AppInsightsSection.BLOCKED_IPS,b.aadBlockedIpsRl,b.aadBlockedIpsRv,b.aadBlockedIpsChip,b.aadIaBlockedIpsChip))
                sections.forEach { section ->
                    val insights=b.mode==StatsViewMode.INSIGHTS
                    val items=b.insightsSnapshots[section.type].orEmpty()
                    if(if(insights) items.isNotEmpty() else section.heading.isVisible) {
                        FlowRow(Modifier.fillMaxWidth().padding(start=20.dp,end=12.dp,top=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(section.type.title), Modifier.weight(1f).align(Alignment.CenterVertically).semantics { heading() }, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                            if(!insights && section.type==AppInsightsSection.ACTIVE_CONNS) Chip(stringResource(R.string.close_all),b.aadCloseConnsChip, "aad_close_conns_chip")
                            Chip(stringResource(R.string.ssv_see_more),if(insights)section.insightsMore else section.more, if (insights) "aad_ia_active_conns_chip" else "aad_active_conns_chip")
                        }
                    }
                    if(insights) { if(items.isNotEmpty()) AppDetailsInsights(section.type, items, b.insightColors[section.type].orEmpty()) }
                    else section.rows.adapter?.Content()
                }
            }
        }
    }
}
@Composable private fun ModeButton(selected:Boolean,icon:Int,label:Int,onClick:()->Unit) {
    val description = stringResource(label)
    OriginalButton("activity_app_details:" + if (icon == R.drawable.ic_view_list) "aad_view_mode_list_btn" else "aad_view_mode_insights_btn",
        onClick, Modifier.semantics { contentDescription = description }, selected = selected,
        segmentIndex = if (icon == R.drawable.ic_view_list) 0 else 1, segmentCount = 2,
        containerColor = themeColor(if(selected)R.attr.accentGood else R.attr.defaultToggleBtnBg),
        leadingIcon = { Icon(painterResource(icon),null,Modifier.size(24.dp),tint=themeColor(if(selected)R.attr.invertedPrimaryTextColor else R.attr.defaultToggleBtnTxt)) }) { }

}
@Composable private fun Chip(label:String,node:WgControlState, sourceId:String) {
    // aad_notes_chip is a MaterialCardView, not a Chip: retain its 18dp card silhouette.
    if (sourceId == "aad_notes_chip") {
        Surface({node.performClick()}, shape=RoundedCornerShape(18.dp), color=themeColor(R.attr.homeScreenBtnBackground)) {
            Text(label, Modifier.padding(horizontal=14.dp, vertical=8.dp), color=themeColor(R.attr.primaryTextColor),
                style=com.celzero.bravedns.ui.compose.utilities.utilityTextStyle(size=12f, family="sans-serif-medium"))
        }
        return
    }
    OriginalButton("activity_app_details:$sourceId", {node.performClick()}, enabled = node.isEnabled && node.isClickable,
        contentColor = node.textColor?.let { androidx.compose.ui.graphics.Color(it) }, backgroundTint = node.backgroundTintList) { Text(label) }
}

@Composable private fun RuleCount(count: WgControlState, node: WgControlState, label: Int, icon: ImageVector) {
    MenuRow(stringResource(label), null, rememberVectorPainter(icon), help = false, end = {
        Text(count.text.toString(), Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        Chevron()
    }) { node.performClick() }
}
@Composable private fun SwitchRow(sourceId: String, row: WgControlState, switch: WgControlState, title: Int, icon: ImageVector, desc: String) {
    PlainCard(Modifier.semantics { role = Role.Switch; toggleableState = ToggleableState(switch.isChecked) }, onClick = { row.performClick() }) {
        RowParts(icon, {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HelpIcon(title)
                OriginalSwitch("activity_app_details:$sourceId", switch.isChecked, onCheckedChange = null)
            }
        }) { Text(stringResource(title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge) }
        // below the switch, where it has the whole width
        if (desc.isNotEmpty()) Text(desc, Modifier.padding(start = if (LocalDensity.current.fontScale > 1.2f) 0.dp else 56.dp, top = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}
