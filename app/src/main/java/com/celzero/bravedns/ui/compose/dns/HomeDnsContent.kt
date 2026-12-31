/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.dns

import androidx.compose.material3.FilledTonalButton
import com.celzero.bravedns.ui.compose.simple.AddressKeyboard
import com.celzero.bravedns.ui.compose.simple.MainButton
import com.celzero.bravedns.ui.compose.simple.SideButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.ui.compose.themeColor

/** What the test of the server at home found. */
sealed interface HomeDnsTest {
    data object Running : HomeDnsTest
    data class Answered(val ms: Long) : HomeDnsTest
    data object Silent : HomeDnsTest
}

/**
 * [router]: address of the router the phone is connected to now, if any.
 * [vpns]: the WireGuard VPNs, by id and name.
 */
@Composable
fun HomeDnsContent(
    saved: HomeDns.Settings,
    router: String?,
    vpns: List<Pair<Int, String>>,
    test: HomeDnsTest?,
    needsLocation: Boolean,
    onTest: (String) -> Unit,
    onSave: (HomeDns.Settings) -> Unit,
    onAskLocation: () -> Unit
) {
    var server by rememberSaveable { mutableStateOf(saved.server.removeSuffix(":53").ifEmpty { router.orEmpty() }) }
    var wifi by rememberSaveable { mutableStateOf(saved.wifiNames.joinToString(", ")) }
    var vpn by rememberSaveable { mutableIntStateOf(saved.vpnId) }
    var strict by rememberSaveable { mutableStateOf(saved.strict) }
    val address = HomeDns.parseServer(server)
    val names = wifi.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    val edited = HomeDns.Settings(true, address.orEmpty(), names, vpn, strict)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.home_dns_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.home_dns_intro), style = MaterialTheme.typography.bodyMedium)

            Heading(R.string.home_dns_server)
            OutlinedTextField(
                server, { server = it }, Modifier.fillMaxWidth().testTag("home_server"),
                label = { Text(stringResource(R.string.home_dns_server_hint)) }, singleLine = true, keyboardOptions = AddressKeyboard,
                isError = server.isNotBlank() && address == null,
                supportingText = if (server.isNotBlank() && address == null) { { Text(stringResource(R.string.home_dns_server_wrong)) } } else null
            )
            if (router != null && router != server) {
                TextButton({ server = router }, Modifier.testTag("home_router")) { Text(stringResource(R.string.home_dns_use_router, router)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton({ address?.let(onTest) }, Modifier.testTag("home_test"), enabled = address != null && test != HomeDnsTest.Running) {
                    Text(stringResource(R.string.home_dns_test))
                }
                TestResult(test)
            }

            Heading(R.string.home_dns_where)
            Text(stringResource(R.string.home_dns_where_text), style = MaterialTheme.typography.bodySmall)
            if (BuildConfig.WIFI_NAMES) OutlinedTextField(
                wifi, { wifi = it }, Modifier.fillMaxWidth().testTag("home_wifi"),
                label = { Text(stringResource(R.string.home_dns_wifi_hint)) }, singleLine = true
            )
            if (names.isNotEmpty() && needsLocation) {
                Text(stringResource(R.string.home_dns_location), color = themeColor(R.attr.accentBad), style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(onAskLocation, Modifier.testTag("home_location")) { Text(stringResource(R.string.home_dns_location_button)) }
            }

            Heading(R.string.home_dns_away)
            Text(stringResource(R.string.home_dns_away_text), style = MaterialTheme.typography.bodySmall)
            Choice(stringResource(R.string.home_dns_away_usual), vpn == HomeDns.NO_VPN, "home_vpn_none") { vpn = HomeDns.NO_VPN }
            vpns.forEach { (id, name) -> Choice(stringResource(R.string.home_dns_away_vpn, name), vpn == id, "home_vpn_$id") { vpn = id } }

            Row(
                Modifier.fillMaxWidth().toggleable(strict, role = Role.Switch) { strict = it }.testTag("home_strict"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(stringResource(R.string.home_dns_strict))
                    Text(stringResource(R.string.home_dns_strict_text), style = MaterialTheme.typography.bodySmall)
                }
                Switch(strict, null)
            }

            MainButton(stringResource(if (saved.enabled) R.string.home_dns_save else R.string.home_dns_turn_on), modifier = Modifier.testTag("home_save"), enabled = address != null && edited != saved) { onSave(edited) }
            if (saved.enabled) {
                SideButton(stringResource(R.string.home_dns_turn_off), modifier = Modifier.testTag("home_off")) { onSave(saved.copy(enabled = false)) }
            }
            Heading(R.string.home_dns_help_title)
            Text(stringResource(R.string.home_dns_help_text), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TestResult(test: HomeDnsTest?) {
    when (test) {
        null -> {}
        HomeDnsTest.Running -> CircularProgressIndicator(Modifier.size(24.dp))
        is HomeDnsTest.Answered -> Text(stringResource(R.string.home_dns_test_ok, test.ms.toString()), Modifier.testTag("home_result"), color = themeColor(R.attr.accentGood))
        HomeDnsTest.Silent -> Text(stringResource(R.string.home_dns_test_bad), Modifier.testTag("home_result"), color = themeColor(R.attr.accentBad))
    }
}

@Composable
private fun Heading(text: Int) {
    Text(stringResource(text), Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun Choice(text: String, on: Boolean, tag: String, pick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = pick).padding(vertical = 8.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(on, null)
        Text(text, Modifier.padding(start = 12.dp))
    }
}
