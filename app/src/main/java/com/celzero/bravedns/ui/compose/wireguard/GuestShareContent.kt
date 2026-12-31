/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.wireguard

import com.celzero.bravedns.ui.compose.simple.MainButton
import com.celzero.bravedns.ui.compose.simple.SideButton
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.GuestShare
import com.celzero.bravedns.ui.compose.themeColor
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun GuestShareContent(
    state: GuestShare.State,
    tunnels: List<Pair<GuestShare.WgTunnel, Boolean>>,
    onStart: (GuestShare.WgTunnel) -> Unit,
    onStop: () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.guest_title), style = MaterialTheme.typography.headlineSmall)
            if (state is GuestShare.State.On) Sharing(state.session, onStop)
            else Setup(state, tunnels, onStart)
        }
    }
}

@Composable
private fun Setup(state: GuestShare.State, tunnels: List<Pair<GuestShare.WgTunnel, Boolean>>, onStart: (GuestShare.WgTunnel) -> Unit) {
    val usable = tunnels.filter { it.second }.map { it.first }
    var chosen by remember(tunnels) { mutableStateOf(usable.firstOrNull()) }
    Text(stringResource(R.string.guest_intro), style = MaterialTheme.typography.bodyMedium)
    if (state is GuestShare.State.Failed) {
        Text(stringResource(state.reason), Modifier.testTag("guest_error"), color = themeColor(R.attr.accentBad))
    }
    if (tunnels.isEmpty()) {
        Text(stringResource(R.string.guest_none))
        return
    }
    Text(stringResource(R.string.guest_pick), style = MaterialTheme.typography.titleSmall)
    tunnels.forEach { (t, hasDns) ->
        Row(
            Modifier.fillMaxWidth().selectable(chosen == t, enabled = hasDns, role = Role.RadioButton) { chosen = t }
                .padding(vertical = 8.dp).testTag("guest_${t.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(chosen == t, null, enabled = hasDns)
            Column(Modifier.padding(start = 12.dp)) {
                Text(t.name)
                if (!hasDns) Text(stringResource(R.string.guest_no_dns), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    val starting = state is GuestShare.State.Starting
    MainButton(stringResource(if (starting) R.string.guest_starting else R.string.guest_start), modifier = Modifier.testTag("guest_start"), enabled = chosen != null && !starting) { chosen?.let(onStart) }
}

@Composable
private fun Sharing(s: GuestShare.Session, onStop: () -> Unit) {
    val qr = remember(s.ssid, s.passphrase) { qrCode(s.wifiQr()) }
    Text(stringResource(R.string.guest_sharing, s.vpnName))
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.guest_step_wifi), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.guest_wifi_name, s.ssid))
            Text(stringResource(R.string.guest_wifi_password, s.passphrase))
        }
    }
    if (qr != null) Image(qr.asImageBitmap(), stringResource(R.string.guest_step_wifi), Modifier.size(240.dp))
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.guest_step_proxy), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.guest_proxy_host, s.host))
            Text(stringResource(R.string.guest_proxy_http, s.httpPort.toString()))
            Text(stringResource(R.string.guest_proxy_socks, s.socksPort.toString()))
            Text(stringResource(R.string.guest_proxy_user, s.userName))
            Text(stringResource(R.string.guest_proxy_password, s.password))
        }
    }
    SideButton(stringResource(R.string.guest_stop), modifier = Modifier.testTag("guest_stop"), onClick = onStop)
}

internal fun qrCode(text: String): Bitmap? =
    try {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, QR_PX, QR_PX, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2))
        val px = IntArray(QR_PX * QR_PX) { if (m.get(it % QR_PX, it / QR_PX)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
        Bitmap.createBitmap(px, QR_PX, QR_PX, Bitmap.Config.ARGB_8888)
    } catch (_: Exception) {
        null
    }

private const val QR_PX = 480
