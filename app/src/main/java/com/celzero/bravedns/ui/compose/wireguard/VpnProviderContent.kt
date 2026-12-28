/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.wireguard

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.celzero.bravedns.R
import com.celzero.bravedns.service.VpnServers

/**
 * VPN services that let their customers download a WireGuard file. The page is the service's own; where the address of
 * the download page itself could not be confirmed, it is the service's front page, and the steps lead on from there.
 */
enum class VpnProvider(val title: String, val url: String, @param:StringRes val steps: Int) {
    NORD("NordVPN", "https://my.nordaccount.com/dashboard/nordvpn/manual-configuration/", R.string.prov_nord),
    SURFSHARK("Surfshark", "https://my.surfshark.com/", R.string.prov_surfshark),
    PROTON("Proton VPN", "https://account.protonvpn.com/downloads", R.string.prov_proton),
    MULLVAD("Mullvad", "https://mullvad.net/en/account/wireguard-config", R.string.prov_mullvad),
    PURE("PureVPN", "https://www.purevpn.com/", R.string.prov_pure),
    IPVANISH("IPVanish", "https://www.ipvanish.com/", R.string.prov_ipvanish),
    WINDSCRIBE("Windscribe", "https://windscribe.com/getconfig/wireguard", R.string.prov_windscribe),
    IVPN("IVPN", "https://www.ivpn.net/account/", R.string.prov_ivpn),
    AIR("AirVPN", "https://airvpn.org/generator/", R.string.prov_air);

    val host: String get() = url.toUri().host.orEmpty()

    companion object {
        /** Popular services without a WireGuard file to download. */
        val WITHOUT_FILE = listOf("ExpressVPN", "CyberGhost", "Private Internet Access")
    }
}

/** A VPN that is here already and can move to another server of its [service], see VpnServers. */
data class SwitchableVpn(val id: Int, val name: String, val service: String)

/**
 * Opens a page in a tab of the user's own browser, above this app. The browser keeps the address bar, the password
 * manager and the cookies to itself, so this app cannot see what is typed there. A WebView could.
 */
fun browserTab(context: Context, url: String): Intent {
    val intent = Intent(Intent.ACTION_VIEW, url.toUri())
    // what androidx.browser does for a tab without a session
    intent.putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
    // name the browser, or else the service's own app may take the link
    val web = Intent(Intent.ACTION_VIEW, Uri.fromParts("http", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    val browser = context.packageManager.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
    // "android" is the chooser: no browser is the default one
    if (browser != null && browser.packageName != "android") intent.setPackage(browser.packageName)
    return intent
}

@Composable
fun VpnProviderContent(
    chosen: VpnProvider?,
    onChoose: (VpnProvider) -> Unit,
    onOpen: (VpnProvider) -> Unit,
    onFile: () -> Unit,
    onPaste: () -> Unit,
    onBack: () -> Unit,
    switchable: List<SwitchableVpn> = emptyList(),
    onChangeServer: (Int) -> Unit = {}
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        androidx.compose.runtime.key(chosen) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(chosen?.title ?: stringResource(R.string.prov_title), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall)
                if (chosen == null) Services(onChoose, onFile) else {
                    Here(switchable.filter { it.service == chosen.title }, onChangeServer)
                    Steps(chosen, onOpen, onFile, onPaste)
                }
                TextButton(onBack, Modifier.testTag("prov_back")) { Text(stringResource(R.string.prov_back)) }
            }
        }
    }
}

@Composable
private fun Services(onChoose: (VpnProvider) -> Unit, onFile: () -> Unit) {
    Text(stringResource(R.string.prov_intro))
    Card {
        VpnProvider.entries.forEachIndexed { i, p ->
            if (i > 0) HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onChoose(p) }.testTag("prov_${p.name}")
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(p.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(painterResource(R.drawable.ic_right_arrow_white), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Section(R.string.prov_other)
    Text(stringResource(R.string.prov_other_text))
    OutlinedButton(onFile, Modifier.fillMaxWidth().testTag("prov_other_file")) { Text(stringResource(R.string.prov_import_file)) }
    Section(R.string.prov_without)
    Text(stringResource(R.string.prov_without_text, VpnProvider.WITHOUT_FILE.joinToString()))
}

@Composable
private fun Here(vpns: List<SwitchableVpn>, onChangeServer: (Int) -> Unit) {
    if (vpns.isEmpty()) return
    Section(R.string.srv_here)
    Text(stringResource(R.string.srv_here_text))
    vpns.forEach { v ->
        Button({ onChangeServer(v.id) }, Modifier.fillMaxWidth().testTag("prov_servers_${v.id}")) { Text(stringResource(R.string.srv_change_of, v.name)) }
    }
}

@Composable
private fun Steps(p: VpnProvider, onOpen: (VpnProvider) -> Unit, onFile: () -> Unit, onPaste: () -> Unit) {
    Section(R.string.prov_step_get)
    Text(stringResource(p.steps), Modifier.testTag("prov_steps"))
    val once = VpnServers.Service.entries.any { it.title == p.title }
    Text(stringResource(if (once) R.string.srv_once else R.string.srv_each, p.title))
    Text(stringResource(R.string.prov_changed), style = MaterialTheme.typography.bodySmall)
    Button({ onOpen(p) }, Modifier.fillMaxWidth().testTag("prov_open")) { Text(stringResource(R.string.prov_open, p.title)) }
    Text(stringResource(R.string.prov_address, p.host), style = MaterialTheme.typography.bodySmall)
    Section(R.string.prov_step_import)
    Button(onFile, Modifier.fillMaxWidth().testTag("prov_file")) { Text(stringResource(R.string.prov_import_file)) }
    OutlinedButton(onPaste, Modifier.fillMaxWidth().testTag("prov_paste")) { Text(stringResource(R.string.wg_paste)) }
    Text(stringResource(R.string.prov_key_tip), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Section(@StringRes text: Int) =
    Text(stringResource(text), Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
