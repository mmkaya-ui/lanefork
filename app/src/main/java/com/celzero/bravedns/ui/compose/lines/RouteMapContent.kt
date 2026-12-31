/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.lines

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.produceState
import com.celzero.bravedns.service.Preview
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.ui.compose.simple.Answer
import com.celzero.bravedns.ui.compose.simple.AppIcon
import com.celzero.bravedns.ui.compose.simple.AppPicker
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.PlainCard
import com.celzero.bravedns.ui.compose.simple.SideButton
import com.celzero.bravedns.ui.compose.simple.PlainScreen
import com.celzero.bravedns.ui.compose.simple.Quiet
import com.celzero.bravedns.ui.compose.simple.SiteDialog
import com.celzero.bravedns.ui.compose.simple.sendChanges
import com.celzero.bravedns.ui.compose.themeColor
import kotlinx.coroutines.launch

interface RoadActions {
    /** Its connections in the last 24 hours, null when unknown. */
    suspend fun past(what: Moving): Preview.Effect?
    /** [road] is null for "with everything else". */
    fun moveApps(uids: Set<Int>, road: String?)
    /** False when [site] is no name of a website. */
    fun moveSite(site: String, road: String?): Boolean
    fun moveRest(road: String)
    fun openVpns()
    fun prove()
    /** Shows what happens to a connection, step by step. */
    fun openLayers()
}

private val LANE = 8.dp
private val LINE = 5.dp
private const val ICONS = 6
private const val SITES = 2

@Composable
internal fun roadName(road: Road): String = if (road.id == Roads.OUTSIDE) stringResource(R.string.mk_outside) else road.name

@Composable
internal fun roadState(road: Road): String = when (road.state) {
    Road.State.OFF -> stringResource(R.string.mk_road_off)
    Road.State.STARTING -> stringResource(R.string.mk_road_starting)
    Road.State.RUNS -> stringResource(R.string.mk_road_runs)
    Road.State.DOWN -> stringResource(if (road.waits) R.string.mk_road_down_waits else R.string.mk_road_down_out)
}

/** The map as it stands on the home screen; it opens the full one. */
@Composable
fun RouteMapCard(map: RoadMap, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    PlainCard(modifier.testTag("route_map"), onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.mk_map_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Quiet(stringResource(R.string.mk_map_change))
        }
        val roads = inUse(map)
        Start(roads)
        roads.forEachIndexed { i, road -> Stop(roads, i) { Short(road) } }
    }
}

/** A VPN that is off and carries nothing would only add noise. */
internal fun inUse(map: RoadMap): List<Road> =
    map.roads.filter { it.id == Roads.OUTSIDE || it.state != Road.State.OFF || it.apps.isNotEmpty() || it.sites.isNotEmpty() }

@Composable
fun RouteMapContent(map: RoadMap, apps: List<RoadApp>, act: RoadActions) {
    var moving by remember { mutableStateOf<Moving?>(null) }
    var adding by remember { mutableStateOf<Pair<Road, Boolean>?>(null) }
    val haptics = LocalHapticFeedback.current
    fun switched() = haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)

    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val names = map.roads.associate { it.id to roadName(it) }
    // no question before a move, as it can be taken back
    fun moved(what: String, to: String?, back: () -> Unit) {
        switched()
        scope.launch {
            messages.currentSnackbarData?.dismiss()
            val text = if (to == null) resources.getString(R.string.mk_moved_rest, what) else resources.getString(R.string.mk_moved, what, names[to].orEmpty())
            if (messages.showSnackbar(text, resources.getString(R.string.mk_undo), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) back()
        }
    }
    val everythingElse = stringResource(R.string.mk_everything_else)

    PlainScreen(R.string.mk_map_title, messages) {
        Quiet(stringResource(R.string.mk_map_about))
        if (map.vpns.isEmpty()) {
            Quiet(stringResource(R.string.mk_map_no_vpn))
            Button(act::openVpns, Modifier.testTag("map_add_vpn")) { Text(stringResource(R.string.mk_add_vpn)) }
        }
        PlainCard {
            Start(map.roads)
            map.roads.forEachIndexed { i, road ->
                Stop(map.roads, i) {
                    Full(road, map.vpns.isNotEmpty(), { moving = it }, onAddApps = { adding = road to true }, onAddSite = { adding = road to false })
                }
            }
        }
        SideButton(stringResource(R.string.mk_layers_title), LaneIcons.Layers, Modifier.testTag("map_layers"), onClick = act::openLayers)
        if (map.vpns.isNotEmpty()) {
            SideButton(stringResource(R.string.mk_prove_title), LaneIcons.Drop, Modifier.testTag("map_prove"), onClick = act::prove)
            TextButton(act::openVpns, Modifier.fillMaxWidth()) { Text(stringResource(R.string.mk_manage_vpns)) }
        }
    }

    moving?.let { m ->
        MoveDialog(m, map, act::past, { moving = null }) { to ->
            moving = null
            if (to == m.from) return@MoveDialog
            when (m) {
                is Moving.App -> {
                    act.moveApps(setOf(m.app.uid), to)
                    moved(m.app.name, to) { act.moveApps(setOf(m.app.uid), m.from) }
                }
                is Moving.Site -> {
                    act.moveSite(m.name, to)
                    moved(m.name, to) { act.moveSite(m.name, m.from) }
                }
                is Moving.Rest -> if (to != null) {
                    act.moveRest(to)
                    moved(everythingElse, to) { act.moveRest(m.from) }
                }
            }
        }
    }
    adding?.let { (road, isApp) ->
        if (isApp) AppPicker(stringResource(R.string.mk_add_apps_to, roadName(road)), apps, road.apps.map { it.uid }.toSet(), { adding = null }) { ticked ->
            val had = road.apps.map { it.uid }.toSet()
            adding = null
            if (ticked != had) switched()
            sendChanges(had, ticked, road.id, act::moveApps)
        }
        else SiteDialog({ adding = null }) { act.moveSite(it, road.id).also { ok -> if (ok) switched() } }
    }
}

sealed interface Moving {
    val from: String

    suspend fun past(): Preview.Effect? = when (this) {
        is App -> Preview.ofApp(app.uid)
        is Site -> Preview.ofSite(name)
        is Rest -> null
    }

    data class App(val app: RoadApp, override val from: String) : Moving
    data class Site(val name: String, override val from: String) : Moving
    data class Rest(override val from: String) : Moving
}

@Composable
internal fun MoveDialog(m: Moving, map: RoadMap, past: suspend (Moving) -> Preview.Effect?, onDismiss: () -> Unit, onMove: (String?) -> Unit) {
    val before by produceState<Preview.Effect?>(null, m) { value = past(m) }
    val what = when (m) {
        is Moving.App -> m.app.name
        is Moving.Site -> m.name
        is Moving.Rest -> stringResource(R.string.mk_everything_else)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mk_move_title, what)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val n = before?.times ?: 0
                if (n > 0) Quiet(pluralStringResource(R.plurals.mk_past_made, n, n), Modifier.padding(bottom = 8.dp).testTag("move_past"))
                map.roads.forEach { r ->
                    Answer("move_${r.id}", r.id == m.from, roadName(r), roadState(r).takeIf { r.id != Roads.OUTSIDE }, { LineDot(r.id) }) { onMove(r.id) }
                }
                if (m !is Moving.Rest) {
                    Answer("move_rest", false, stringResource(R.string.mk_with_rest),
                        stringResource(if (m is Moving.App) R.string.mk_with_rest_app else R.string.mk_with_rest_site)) { onMove(null) }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.lbl_cancel)) } }
    )
}

/** What a road carries, in one or two lines. */
@Composable
private fun Short(road: Road) {
    Name(road)
    if (road.apps.isNotEmpty()) {
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            road.apps.take(ICONS).forEach { AppIcon(it, 24.dp) }
            if (road.apps.size > ICONS) Quiet("+${road.apps.size - ICONS}")
        }
    }
    if (road.sites.isNotEmpty()) {
        val more = road.sites.size - SITES
        Quiet(road.sites.take(SITES).joinToString(", ") + if (more > 0) " +$more" else "")
    }
    if (road.takesRest) Quiet(stringResource(if (road.apps.isEmpty() && road.sites.isEmpty()) R.string.mk_everything else R.string.mk_everything_else))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Full(road: Road, canMove: Boolean, onMove: (Moving) -> Unit, onAddApps: () -> Unit, onAddSite: () -> Unit) {
    Name(road)
    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
        road.apps.forEach { app ->
            AssistChip({ onMove(Moving.App(app, road.id)) }, { Text(app.name) }, Modifier.testTag("app_${app.uid}"), leadingIcon = { AppIcon(app, 20.dp) })
        }
        road.sites.forEach { site -> AssistChip({ onMove(Moving.Site(site, road.id)) }, { Text(site) }, Modifier.testTag("site_$site")) }
        if (road.takesRest) AssistChip({ if (canMove) onMove(Moving.Rest(road.id)) }, { Text(stringResource(R.string.mk_everything_else)) }, Modifier.testTag("rest"))
    }
    if (canMove) FlowRow {
        TextButton(onAddApps, Modifier.testTag("add_apps_${road.id}")) { Text(stringResource(R.string.mk_add_apps)) }
        TextButton(onAddSite, Modifier.testTag("add_site_${road.id}")) { Text(stringResource(R.string.mk_add_site)) }
    }
}

@Composable
private fun Name(road: Road) {
    Text(roadName(road), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
    if (road.id != Roads.OUTSIDE) {
        Text(roadState(road), style = MaterialTheme.typography.bodyMedium, color = when (road.state) {
            Road.State.RUNS -> themeColor(R.attr.chipTextPositive)
            Road.State.DOWN -> themeColor(R.attr.accentBad)
            else -> themeColor(R.attr.primaryLightColorText)
        })
    }
}

/** The phone, where all lines begin. */
@Composable
private fun Start(roads: List<Road>) {
    val colors = roads.map { trackColor(it) }
    Box(Modifier.fillMaxWidth().padding(top = 8.dp).drawBehind {
        colors.forEachIndexed { k, c ->
            val x = lane(k, roads.size).toPx()
            drawLine(c, Offset(x, size.height / 2), Offset(x, size.height), LINE.toPx(), StrokeCap.Butt)
        }
    }) {
        Text(stringResource(R.string.mk_this_phone), Modifier.padding(start = tracksWidth(roads.size), top = 6.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * One road: its line leaves the bundle to the right, and those of the roads below run on. The
 * first road takes the outermost lane, so that no line ever crosses another.
 */
@Composable
private fun Stop(roads: List<Road>, index: Int, content: @Composable ColumnScope.() -> Unit) {
    val road = roads[index]
    val colors = roads.map { trackColor(it) }
    val stopped = themeColor(R.attr.accentBad)
    Column(
        Modifier.fillMaxWidth().drawBehind {
            val stroke = LINE.toPx()
            for (k in index + 1 until roads.size) {
                val x = lane(k, roads.size).toPx()
                drawLine(colors[k], Offset(x, 0f), Offset(x, size.height), stroke, StrokeCap.Butt)
            }
            val x = lane(index, roads.size).toPx()
            val y = 24.dp.toPx()
            val r = 10.dp.toPx()
            val end = tracksWidth(roads.size).toPx() - 12.dp.toPx()
            val bend = Path().apply { moveTo(x, 0f); lineTo(x, y - r); quadraticTo(x, y, x + r, y); lineTo(if (road.state == Road.State.DOWN) maxOf(x + r, end - 12.dp.toPx()) else end, y) }
            val gaps = if (road.state == Road.State.OFF || road.state == Road.State.STARTING) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
            drawPath(bend, colors[index], style = Stroke(stroke, cap = StrokeCap.Butt, pathEffect = gaps))
            // a signal at red, or the station
            if (road.state == Road.State.DOWN) drawCircle(stopped, 5.dp.toPx(), Offset(end, y))
            else drawCircle(colors[index], 5.dp.toPx(), Offset(end, y))
        }.padding(start = tracksWidth(roads.size), top = 12.dp, bottom = 6.dp),
        content = content
    )
}

@Composable
private fun trackColor(road: Road): Color = lineColor(road.id).copy(alpha = if (road.state == Road.State.OFF && road.id != Roads.OUTSIDE) 0.4f else 1f)

private fun lane(k: Int, n: Int) = 4.dp + LANE * (n - 1 - k)

private fun tracksWidth(n: Int) = 4.dp + LANE * (n - 1) + 48.dp
