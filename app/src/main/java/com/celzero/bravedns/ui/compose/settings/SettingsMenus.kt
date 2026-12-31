// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.settings

import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import androidx.compose.ui.platform.testTag
import com.celzero.bravedns.ui.compose.chrome.pageInsets
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.chrome.homeNavigationClearance
import com.celzero.bravedns.ui.compose.simple.Group
import com.celzero.bravedns.ui.compose.simple.MenuRow
import com.celzero.bravedns.ui.compose.simple.PageTitle
import com.celzero.bravedns.ui.compose.themeColor
import com.celzero.bravedns.ui.compose.wireguard.WgControlState

class ConfigureMenuState(context: Context) {
    val fsAppsCard = WgControlState()
    val fsAppsTv = WgControlState().apply { text = context.getString(R.string.apps_info_title) }
    val fsDnsCard = WgControlState()
    val fsDnsTv = WgControlState().apply { text = context.getString(R.string.dns_mode_info_title) }
    val fsFirewallCard = WgControlState()
    val fsFirewallTv = WgControlState().apply { text = context.getString(R.string.firewall_mode_info_title) }
    val fsProxyCard = WgControlState()
    val fsProxyTv = WgControlState().apply { text = context.getString(R.string.cd_custom_dns_proxy_name_default) }
    val fsNetworkCard = WgControlState()
    val fsNetworkTv = WgControlState().apply { text = context.getString(R.string.lbl_network) }
    val fsOthersCard = WgControlState()
    val fsOthersTv = WgControlState().apply { text = context.getString(R.string.title_settings) }
    val fsLogsCard = WgControlState()
    val fsLogsTv = WgControlState().apply { text = context.getString(R.string.lbl_logs) }
    val fsAntiCensorshipCard = WgControlState()
    val fsAntiCensorshipTv = WgControlState().apply { text = context.getString(R.string.anti_censorship_title) }
    val simpleView = WgControlState()
    val about = WgControlState()
    val fsAdvancedCard = WgControlState()
    val fsAdvancedTv = WgControlState().apply { text = context.getString(R.string.lbl_advanced) }
}

@Composable
/** [simple]: the home screen shows the simple view. */
fun ConfigureMenuContent(b: ConfigureMenuState, simple: Boolean = false) {
    Surface(color = themeColor(R.attr.background)) {
        Column(Modifier.fillMaxSize().pageInsets().verticalScroll(rememberScrollState()).padding(bottom = homeNavigationClearance(90.dp, contentGap = 10.dp))) {
            PageTitle(stringResource(R.string.nav_settings))
            ConfigureGroup(R.string.fs_configure_category_protection) {
                if (b.fsDnsCard.isVisible) ConfigureMenuRow(b.fsDnsTv.text.toString(), stringResource(R.string.dns_mode_info_explanation_new), R.drawable.dns_home_screen) { b.fsDnsCard.performClick() }
                if (b.fsFirewallCard.isVisible) ConfigureMenuRow(b.fsFirewallTv.text.toString(), stringResource(R.string.firewall_mode_info_explanation_new), R.drawable.firewall_home_screen) { b.fsFirewallCard.performClick() }
                if (b.fsProxyCard.isVisible) ConfigureMenuRow(b.fsProxyTv.text.toString(), stringResource(R.string.fs_configure_proxy_desc), R.drawable.ic_proxy) { b.fsProxyCard.performClick() }
                if (b.fsAntiCensorshipCard.isVisible) ConfigureMenuRow(b.fsAntiCensorshipTv.text.toString(), stringResource(R.string.anti_censorship_desc), R.drawable.ic_anti_dpi) { b.fsAntiCensorshipCard.performClick() }
            }
            ConfigureGroup(R.string.fs_configure_category_apps_activity) {
                if (b.fsAppsCard.isVisible) ConfigureMenuRow(b.fsAppsTv.text.toString(), stringResource(R.string.fs_configure_apps_desc), R.drawable.ic_app_info_accent) { b.fsAppsCard.performClick() }
                if (b.fsLogsCard.isVisible) ConfigureMenuRow(b.fsLogsTv.text.toString(), stringResource(R.string.fs_configure_logs_desc), R.drawable.ic_logs_accent) { b.fsLogsCard.performClick() }
            }
            ConfigureGroup(R.string.fs_configure_category_system) {
                if (b.fsNetworkCard.isVisible) ConfigureMenuRow(b.fsNetworkTv.text.toString(), stringResource(R.string.fs_configure_network_desc), R.drawable.ic_network_tunnel) { b.fsNetworkCard.performClick() }
                if (b.fsOthersCard.isVisible) ConfigureMenuRow(b.fsOthersTv.text.toString(), stringResource(R.string.fs_configure_others_desc), R.drawable.ic_other_settings) { b.fsOthersCard.performClick() }
                if (b.fsAdvancedCard.isVisible) ConfigureMenuRow(b.fsAdvancedTv.text.toString(), stringResource(R.string.fs_configure_advanced_desc), R.drawable.ic_advanced_settings) { b.fsAdvancedCard.performClick() }
                MenuRow(stringResource(if (simple) R.string.mk_advanced else R.string.mk_simple), stringResource(if (simple) R.string.set_detailed_note else R.string.set_simple_note),
                    rememberVectorPainter(LaneIcons.Eye), Modifier.testTag("switch_view"), help = false) { b.simpleView.performClick() }
                MenuRow(stringResource(R.string.title_about), stringResource(R.string.set_about_note), rememberVectorPainter(LaneIcons.Help), Modifier.testTag("to_about"), help = false) { b.about.performClick() }
            }
        }
    }
}

@Composable
private fun ConfigureGroup(title: Int, content: @Composable ColumnScope.() -> Unit) =
    Group(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), stringResource(title), content)

@Composable
private fun ConfigureMenuRow(title: String, description: String, icon: Int, onClick: () -> Unit) =
    MenuRow(title, description, painterResource(icon), onClick = onClick)

class FirewallSettingsMenuState(context: Context) {
    val customIpDomainUniversalRl = WgControlState()
    val universalFirewallRl = WgControlState()
    val appWiseIpDomainRl = WgControlState()
}

@Composable
fun FirewallSettingsMenuContent(b: FirewallSettingsMenuState) {
    SettingsPage(stringResource(R.string.firewall_mode_info_title)) {
        Group(Modifier.padding(horizontal = 16.dp)) {
            ConfigureMenuRow(stringResource(R.string.univ_firewall_heading), stringResource(R.string.universal_firewall_explanation), R.drawable.universal_firewall) { b.universalFirewallRl.performClick() }
            ConfigureMenuRow(stringResource(R.string.univ_view_blocked_ip), stringResource(R.string.univ_view_blocked_ip_desc), R.drawable.universal_ip_rule) { b.customIpDomainUniversalRl.performClick() }
        }
        Group(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), stringResource(R.string.lbl_app_wise)) {
            ConfigureMenuRow(stringResource(R.string.app_ip_domain_rules), stringResource(R.string.app_ip_domain_rules_desc), R.drawable.ic_ip_address) { b.appWiseIpDomainRl.performClick() }
        }
    }
}
