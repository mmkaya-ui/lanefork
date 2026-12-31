/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.wireguard

import com.celzero.bravedns.ui.compose.simple.SideButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.VpnServers.Place

/** [places] is null until there is an answer. [failed]: there is none. [moving]: the place that is being changed to. */
data class VpnServersState(
    val service: String,
    val vpn: String,
    val places: List<Place>? = null,
    val current: String? = null,
    val failed: Boolean = false,
    val moving: String? = null
)

@Composable
fun VpnServersContent(state: VpnServersState, onRetry: () -> Unit, onPick: (Place) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val places = state.places.orEmpty()
    val found = remember(places, search) {
        val words = search.trim().split(' ').filter { it.isNotEmpty() }
        places.filter { p -> words.all { w -> p.city.contains(w, true) || p.country.contains(w, true) || p.servers.any { it.name.contains(w, true) } } }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().testTag("servers"), contentPadding = PaddingValues(20.dp)) {
            item {
                Text(stringResource(R.string.srv_title, state.service), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.srv_intro, state.vpn), Modifier.padding(top = 8.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            if (state.failed) item { Failed(state.service, onRetry) }
            else if (state.places == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().testTag("servers_busy")) }
            else {
                item {
                    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("servers_search"),
                        label = { Text(stringResource(R.string.srv_search)) }, singleLine = true)
                    if (found.isEmpty()) Text(stringResource(R.string.srv_none))
                }
                items(found, { it.id }) { p -> Row(p, p.id == state.current, p.id == state.moving, state.moving == null) { onPick(p) } }
            }
        }
    }
}

@Composable
private fun Failed(service: String, onRetry: () -> Unit) {
    Text(stringResource(R.string.srv_failed, service), Modifier.testTag("servers_failed"))
    SideButton(stringResource(R.string.srv_retry), modifier = Modifier.padding(top = 8.dp).testTag("servers_retry"), onClick = onRetry)
}

@Composable
private fun Row(p: Place, current: Boolean, moving: Boolean, enabled: Boolean, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(current, enabled = enabled, role = Role.RadioButton) { if (!current) onPick() }
            .padding(vertical = 6.dp).testTag("server_${p.city}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(p.city.ifBlank { p.country }, style = MaterialTheme.typography.bodyLarge, fontWeight = if (current) FontWeight.Bold else null)
            val load = p.load?.let { stringResource(R.string.srv_load, it) }
            val count = if (p.count > 1) pluralStringResource(R.plurals.srv_count, p.count, p.count) else null
            Text(listOfNotNull(p.country.ifBlank { null }, count, load).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
        if (moving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else RadioButton(current, null, enabled = enabled)
    }
}
