/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.lines

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.content.res.Resources
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.ui.compose.simple.BigTitle
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.Moves
import com.celzero.bravedns.ui.compose.simple.Paint

/** Where a line ends: its name and what goes there. [dotted]: nothing passes at the moment. */
internal data class Station(val id: String, val name: String, val note: String, val ground: Color, val ink: Color, val line: Color, val dotted: Boolean = false)

/** More stations than this would push the buttons off the screen. The last one then counts the others. */
private const val STATIONS = 4

/** What the lines of [map] show. While nothing [running] everything goes direct, and [resting] says why. */
@Composable
internal fun stationsOf(map: RoadMap, running: Boolean, resting: String): List<Station> =
    stationsOf(LocalResources.current, map, running, resting)

/** [most]: how many there is room for. */
internal fun stationsOf(r: Resources, map: RoadMap, running: Boolean, resting: String, most: Int = STATIONS): List<Station> {
    val roads = inUse(map).ifEmpty { listOf(Road(Roads.OUTSIDE, "", Road.State.OFF, takesRest = true, waits = false, apps = emptyList(), sites = emptyList())) }
    val direct = r.getString(R.string.lane_direct)
    val all = roads.map { road ->
        val name = if (road.id == Roads.OUTSIDE) direct else road.name
        if (!running) return@map Station(road.id, name, if (road.id == Roads.OUTSIDE) r.getString(R.string.lane_all_direct) else resting, Paint.Resting, Paint.OnResting, Paint.RestingLine, dotted = true)
        when (road.state) {
            Road.State.DOWN -> Station(road.id, name, r.getString(if (road.waits) R.string.lane_down_waits else R.string.lane_down_out), Paint.Red, Paint.Navy, Paint.Red, dotted = true)
            Road.State.OFF -> if (road.id == Roads.OUTSIDE) Station(road.id, name, carries(r, road, roads.size == 1), Paint.Grey, Paint.Navy, Paint.Grey)
                else Station(road.id, name, r.getString(R.string.mk_road_off), Paint.Resting, Paint.OnResting, Paint.RestingLine, dotted = true)
            else -> Lines.fillOf(road.id).let { c ->
                Station(road.id, name, if (road.state == Road.State.STARTING) r.getString(R.string.mk_road_starting) else carries(r, road, roads.size == 1), c, Paint.Navy, c, dotted = road.state == Road.State.STARTING)
            }
        }
    }
    if (all.size <= most) return all
    // the ones that are in trouble must not be among those that are only counted, and one that is off comes last
    val sorted = all.zip(roads).sortedBy { (_, road) -> weightOf(road) }.map { it.first }
    if (most == 1) return sorted.take(1)
    val end = all.last().takeIf { most > 2 && it.id == Roads.OUTSIDE }
    val shown = (sorted - setOfNotNull(end)).take(most - if (end != null) 2 else 1) + listOfNotNull(end)
    return shown + Station("more", r.getString(R.string.mk_say_more, all.size - shown.size), "", Paint.Resting, Paint.OnResting, Paint.RestingLine)
}

private fun weightOf(road: Road) = when {
    road.state == Road.State.DOWN -> 0
    road.state == Road.State.OFF -> 3
    road.takesRest || road.apps.isNotEmpty() || road.sites.isNotEmpty() -> 1
    else -> 2
}

/** What goes over [road], in a few words. */
internal fun carries(r: Resources, road: Road, alone: Boolean): String {
    val names = road.apps.map { it.name } + road.sites
    val else_ = r.getString(if (alone || names.isEmpty() && road.takesRest && road.id != Roads.OUTSIDE) R.string.mk_everything else R.string.mk_everything_else)
    val said = if (names.isEmpty()) "" else names.take(2).joinToString(", ") + if (names.size > 2) " +${names.size - 2}" else ""
    return when {
        road.takesRest && said.isEmpty() -> else_
        road.takesRest -> "$else_, $said"
        said.isEmpty() -> r.getString(R.string.lane_nothing)
        else -> said
    }
}

/**
 * The top of the home screen: in large words how things stand, and below them the lines from this
 * phone to where everything goes. It is dark in every theme, so that the lines shine.
 */
@Composable
internal fun LaneHero(
    title: String,
    note: String,
    stations: List<Station>,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    /** beside the rest of the page instead of above it */
    beside: Boolean = false,
    onTitle: (() -> Unit)? = null,
    top: (@Composable RowScope.() -> Unit)? = null,
    onStation: ((String) -> Unit)? = null,
    middle: @Composable ColumnScope.() -> Unit = {}
) {
    val behind = behindClock()
    if (behind) LightClock()
    val shape = when {
        beside -> RoundedCornerShape(topEnd = 46.dp, bottomEnd = 46.dp)
        behind -> RoundedCornerShape(bottomStart = 46.dp, bottomEnd = 46.dp)
        else -> RoundedCornerShape(46.dp)
    }
    val clock = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
    val ink by animateColorAsState(color, Moves.color(), label = "title")
    Column((if (behind) modifier else modifier.windowInsetsPadding(clock)).fillMaxWidth().clip(shape).background(Paint.Navy)
        .then(if (beside) Modifier.verticalScroll(rememberScrollState()) else Modifier).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start)).padding(top = 12.dp, bottom = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), Modifier.weight(1f), color = Paint.OnNavy, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp))
            top?.invoke(this)
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("status").then(if (onTitle != null) Modifier.clickable(onClick = onTitle) else Modifier)) {
                BigTitle(title, Modifier.padding(top = 6.dp), ink, 43.sp, 48.dp)
                if (note.isNotEmpty()) Text(note, Modifier.padding(top = 8.dp), color = Paint.OnNavy, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
            }
            middle()
        }
        Spacer(Modifier.height(28.dp))
        LaneMap(stations, onStation = onStation)
    }
}

/** A round button on the dark top. */
@Composable
internal fun HeroButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(Paint.Resting).clickable(role = Role.Button, onClick = onClick).testTag(tag), Alignment.Center) {
        Icon(icon, label, Modifier.size(22.dp), tint = Color.White)
    }
}

private val PHONE_START = 24.dp
private val PHONE_WIDTH = 52.dp
private val PHONE_HEIGHT = 68.dp
private val GAP = 17.dp
private const val DRAWN_MS = 900

/** The phone, the lines and the stations. The lines follow the stations, however tall large letters make them. */
@Composable
internal fun LaneMap(stations: List<Station>, modifier: Modifier = Modifier, onStation: ((String) -> Unit)? = null) {
    val drawn = remember { Animatable(0f) }
    // once when it appears and again when lines come or go; with animations turned off in Android they are simply there
    LaunchedEffect(stations.map { it.id to it.dotted }) {
        drawn.snapTo(0f)
        drawn.animateTo(1f, tween(DRAWN_MS, easing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)))
    }
    val middles = remember { mutableStateListOf<Float>() }
    val picture = stringResource(R.string.mk_this_phone)
    Layout(
        {
            Box(Modifier.size(PHONE_WIDTH, PHONE_HEIGHT).clip(RoundedCornerShape(20.dp)).background(Color.White).semantics { contentDescription = picture }, Alignment.Center) {
                Icon(LaneIcons.Phone, null, Modifier.size(28.dp), tint = Paint.Navy)
            }
            stations.forEach { StationPill(it, onStation) }
        },
        modifier.fillMaxWidth().drawBehind {
            if (middles.size == stations.size) scale(if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, 1f) { lanes(stations, middles, pillStart(size.width), drawn.value) }
        }
    ) { parts, room ->
        val width = room.maxWidth
        val start = pillStart(width.toFloat()).toInt()
        val phone = parts[0].measure(room.copy(minWidth = 0, minHeight = 0))
        val pills = parts.drop(1).map { it.measure(androidx.compose.ui.unit.Constraints.fixedWidth((width - start - 24.dp.roundToPx()).coerceAtLeast(0))) }
        val gap = GAP.roundToPx()
        val tall = pills.sumOf { it.height } + gap * (pills.size - 1).coerceAtLeast(0)
        val height = maxOf(tall, phone.height)
        var y = (height - tall) / 2
        val places = pills.map { p -> y.also { y += p.height + gap } }
        val centres = pills.mapIndexed { i, p -> places[i] + p.height / 2f }
        if (middles.toList() != centres) { middles.clear(); middles.addAll(centres) }
        layout(width, height) {
            phone.placeRelative(PHONE_START.roundToPx(), (height - phone.height) / 2)
            pills.forEachIndexed { i, p -> p.placeRelative(start, places[i]) }
        }
    }
}

private fun androidx.compose.ui.unit.Density.pillStart(width: Float) = minOf(width * 0.405f, 200.dp.toPx())

private fun DrawScope.lanes(stations: List<Station>, middles: List<Float>, pill: Float, drawn: Float) {
    val from = (PHONE_START + PHONE_WIDTH - 14.dp).toPx()
    val stroke = 15.dp.toPx()
    val bend = pill - 24.dp.toPx()
    // the ways of the lines out of the phone lie side by side, however many there are
    val step = minOf(19.dp.toPx(), (PHONE_HEIGHT - 26.dp).toPx() / (stations.size - 1).coerceAtLeast(1))
    stations.forEachIndexed { i, s ->
        val y = size.height / 2 + (i - (stations.size - 1) / 2f) * step
        val to = middles[i]
        val whole = Path().apply {
            moveTo(from, y)
            cubicTo(from + (bend - from) * 0.58f, y, from + (bend - from) * 0.42f, to, bend, to)
            lineTo(pill + 18.dp.toPx(), to)
        }
        val measure = PathMeasure().apply { setPath(whole, false) }
        val path = Path().also { measure.getSegment(0f, measure.length * drawn, it, true) }
        drawPath(path, s.line, style = Stroke(stroke, cap = StrokeCap.Round, pathEffect = if (s.dotted) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 24.dp.toPx())) else null))
    }
}

@Composable
private fun StationPill(s: Station, onStation: ((String) -> Unit)?) {
    val ground by animateColorAsState(s.ground, Moves.color(), label = "station")
    Column(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(30.dp)).background(ground)
            .then(if (onStation != null) Modifier.clickable(role = Role.Button) { onStation(s.id) } else Modifier)
            .testTag("station_${s.id}").padding(horizontal = 18.dp, vertical = 8.dp),
        Arrangement.Center
    ) {
        Text(s.name, color = s.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 21.sp))
        if (s.note.isNotEmpty()) Text(s.note, color = s.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 18.sp))
    }
}

/** On a wide screen the clock stands above more than the dark top, so there the top begins below it. */
@Composable
private fun behindClock(): Boolean = LocalConfiguration.current.screenWidthDp < 600

/** For the page with the dark top: what is moved up behind the clock must not make it unreadable. */
@Composable
internal fun Modifier.darkClock(): Modifier {
    if (!behindClock()) return this
    val height = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    return drawWithContent {
        drawContent()
        drawRect(Paint.Navy, size = Size(size.width, height))
    }
}

/** The clock and the signs next to it stand on the dark top, so they are light as long as it is there. */
@Composable
internal fun LightClock() {
    val view = LocalView.current
    val window = androidx.activity.compose.LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}
