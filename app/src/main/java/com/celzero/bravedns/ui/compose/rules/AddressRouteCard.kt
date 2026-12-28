/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.compose.rules

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.AddressRoute
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.ui.compose.lines.LineDot
import com.celzero.bravedns.ui.compose.lines.Points
import com.celzero.bravedns.ui.compose.lines.lineColor
import com.celzero.bravedns.ui.compose.settings.SettingsCard
import com.celzero.bravedns.ui.compose.themeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

internal data class RouteTunnel(val id: String, val name: String, val active: Boolean)

internal fun routeTunnels(): List<RouteTunnel> =
    WireguardManager.getAllMappings()
        .map { RouteTunnel(ID_WG_BASE + it.id, it.name.ifEmpty { ID_WG_BASE + it.id }, it.isActive) }
        .sortedBy { it.name.lowercase() }

/** One line on where the address goes, or null when it has no route of its own. */
internal fun routeSummary(context: Context, spec: String, tunnels: List<RouteTunnel>): String? {
    val route = AddressRoute.parse(spec) ?: return null
    val names = route.tunnels.joinToString(", ") { id -> tunnels.find { it.id == id }?.name ?: id }
    return when (route.mode) {
        AddressRoute.Mode.DIRECT -> context.getString(R.string.route_summary_direct)
        AddressRoute.Mode.AVOID -> context.getString(R.string.route_summary_avoid, names)
        AddressRoute.Mode.VIA ->
            when {
                route.tunnels.isEmpty() -> context.getString(R.string.route_summary_removed)
                route.directIfDown -> context.getString(R.string.route_summary_via_fallback, names)
                else -> context.getString(R.string.route_summary_via, names)
            }
    }
}

/**
 * Loads and stores the route of one address. [save] must return once the rule is stored; open
 * connections of [uid] are closed after that, as they would otherwise stay on their old path.
 */
@Composable
internal fun AddressRouteCard(
    uid: Int,
    domain: Boolean,
    load: suspend () -> String,
    save: suspend (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val persistentState = remember { GlobalContext.get().get<PersistentState>() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var spec by remember { mutableStateOf<String?>(null) }
    var tunnels by remember { mutableStateOf<List<RouteTunnel>>(emptyList()) }
    LaunchedEffect(uid) {
        withContext(Dispatchers.IO) {
            val s = load()
            val t = routeTunnels()
            withContext(Dispatchers.Main) { tunnels = t; spec = s }
        }
    }
    val current = spec ?: return
    AddressRoutePicker(current, tunnels, domain && !persistentState.enableDnsAlg, modifier) { route ->
        val next = route?.encode().orEmpty()
        if (next == spec) return@AddressRoutePicker
        spec = next
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        scope.launch(Dispatchers.IO) {
            save(next)
            VpnController.closeConnectionsIfNeeded(uid, "address-route-changed")
        }
    }
}

/** Presentation only. [onRoute] gets null when the address follows the app again. */
@Composable
internal fun AddressRoutePicker(
    spec: String,
    tunnels: List<RouteTunnel>,
    sharedIpHint: Boolean,
    modifier: Modifier = Modifier,
    onRoute: (AddressRoute?) -> Unit
) {
    val saved = AddressRoute.parse(spec)
    // a mode that still needs a vpn to be picked; nothing is stored until one is
    var pending by remember(spec) { mutableStateOf<AddressRoute.Mode?>(null) }
    val mode = pending ?: saved?.mode
    // tunnels that were deleted meanwhile can no longer be unticked, so drop them here
    val picked = if (pending != null) emptyList() else saved?.tunnels.orEmpty().filter { id -> tunnels.any { it.id == id } }

    fun choose(next: AddressRoute.Mode) {
        if (mode == next) return
        // a single vpn needs no second tap
        val keep = saved?.tunnels.orEmpty().ifEmpty { if (tunnels.size == 1) listOf(tunnels[0].id) else emptyList() }
        if (keep.isEmpty()) pending = next else onRoute(AddressRoute(next, keep))
    }

    SettingsCard(modifier, horizontalContentPadding = 12.dp) {
        Column(Modifier.selectableGroup()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.route_heading), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Points(mode != null, picked.firstOrNull()?.takeIf { mode == AddressRoute.Mode.VIA }?.let { lineColor(it) } ?: themeColor(R.attr.primaryTextColor))
            }
            RouteOption("auto", mode == null, R.string.route_auto, R.string.route_auto_desc) { pending = null; onRoute(null) }
            RouteOption("direct", mode == AddressRoute.Mode.DIRECT, R.string.route_direct, R.string.route_direct_desc) {
                pending = null
                onRoute(AddressRoute(AddressRoute.Mode.DIRECT))
            }
            if (tunnels.isNotEmpty()) {
                RouteOption("via", mode == AddressRoute.Mode.VIA, R.string.route_via, R.string.route_via_desc) { choose(AddressRoute.Mode.VIA) }
                RouteOption("avoid", mode == AddressRoute.Mode.AVOID, R.string.route_avoid, R.string.route_avoid_desc) { choose(AddressRoute.Mode.AVOID) }
            } else {
                Text(stringResource(R.string.route_no_vpns), Modifier.padding(vertical = 8.dp), fontSize = 12.sp)
            }
        }
        val removed = pending == null && saved?.mode == AddressRoute.Mode.VIA && picked.isEmpty()
        if (removed) Text(stringResource(R.string.route_removed), Modifier.padding(vertical = 8.dp).testTag("route_removed"),
            fontSize = 12.sp, color = themeColor(R.attr.accentBad))
        if (mode == AddressRoute.Mode.VIA || mode == AddressRoute.Mode.AVOID) {
            tunnels.forEach { t ->
                val on = t.id in picked
                // the last one stays ticked: an empty list would silently mean something else
                val locked = on && picked.size == 1
                Row(Modifier.fillMaxWidth().padding(start = 24.dp)
                    .toggleable(on, enabled = !locked, role = Role.Checkbox) { add ->
                        val next = if (add) picked + t.id else picked - t.id
                        onRoute(AddressRoute(mode, next, mode == AddressRoute.Mode.VIA && saved?.directIfDown == true))
                    }.padding(vertical = 6.dp).testTag("route_tunnel_${t.id}"), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null)
                    LineDot(t.id, Modifier.padding(start = 12.dp))
                    Text(if (t.active) t.name else stringResource(R.string.route_vpn_off, t.name), Modifier.padding(start = 12.dp), fontSize = 14.sp)
                }
            }
        }
        if (mode == AddressRoute.Mode.VIA && picked.isNotEmpty()) {
            val fallback = saved?.directIfDown == true
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)
                .toggleable(fallback, role = Role.Switch) { onRoute(AddressRoute(AddressRoute.Mode.VIA, picked, it)) }
                .testTag("route_fallback"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(stringResource(R.string.route_direct_if_down), fontSize = 14.sp)
                    Text(stringResource(R.string.route_direct_if_down_desc), fontSize = 12.sp)
                }
                Switch(fallback, null)
            }
        }
        if (sharedIpHint && mode != null) Text(stringResource(R.string.route_accuracy), Modifier.padding(vertical = 8.dp), fontSize = 12.sp)
    }
}

@Composable
private fun RouteOption(tag: String, selected: Boolean, title: Int, desc: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp).testTag("route_$tag"),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(title), fontSize = 14.sp)
            Text(stringResource(desc), fontSize = 12.sp)
        }
    }
}

/** The route shown under a rule in the rule list. */
@Composable
internal fun RouteSummaryLine(spec: String) {
    if (spec.isEmpty()) return
    val context = LocalContext.current
    val text = remember(spec, context) { routeSummary(context, spec, routeTunnels()) } ?: return
    val line = remember(spec) { AddressRoute.parse(spec)?.takeIf { it.mode == AddressRoute.Mode.VIA }?.tunnels?.firstOrNull() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (line != null) LineDot(line, Modifier.padding(end = 6.dp), 8.dp)
        Text(text, fontSize = 11.sp, color = themeColor(R.attr.chipTextPositive))
    }
}
