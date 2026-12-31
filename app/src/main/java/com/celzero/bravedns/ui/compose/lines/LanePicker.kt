/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.lines

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.Moves
import com.celzero.bravedns.ui.compose.simple.Paint
import com.celzero.bravedns.ui.compose.themeColor

/** What an app can be told: a line of its own, or one of these two. Any other id is that of a [Road]. */
internal object Lane {
    /** wherever everything goes that has no line of its own */
    const val REST = "rest"
    /** it stays offline */
    const val NONE = "none"
}

/** [chosen]: a [Road] or one of [Lane]. */
data class AppLane(val map: RoadMap, val chosen: String)

/** One line for one app. The chosen row is taller and has the colour of its line. */
@Composable
internal fun LanePicker(lane: AppLane, modifier: Modifier = Modifier, onChoose: (String) -> Unit) {
    Column(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(3.dp)) {
        val rest = lane.map.roads.firstOrNull { it.takesRest }
        LaneRow(Lane.REST, stringResource(R.string.mk_with_rest), if (rest == null) null else roadOf(rest), rest?.let { Lines.fillOf(it.id) } ?: Paint.Grey, lane.chosen, onChoose, first = true)
        lane.map.vpns.forEach { LaneRow(it.id, it.name, stateOf(it), Lines.fillOf(it.id), lane.chosen, onChoose) }
        LaneRow(Roads.OUTSIDE, stringResource(R.string.lane_direct), stringResource(R.string.lane_direct_note), Paint.Grey, lane.chosen, onChoose)
        LaneRow(Lane.NONE, stringResource(R.string.lane_offline), null, Paint.Red, lane.chosen, onChoose, last = true)
    }
}

@Composable
private fun roadOf(road: Road) = if (road.id == Roads.OUTSIDE) stringResource(R.string.lane_direct) else road.name

@Composable
private fun stateOf(road: Road): String? = when (road.state) {
    Road.State.OFF -> stringResource(R.string.mk_road_off)
    Road.State.STARTING -> stringResource(R.string.mk_road_starting)
    Road.State.RUNS -> null
    Road.State.DOWN -> stringResource(if (road.waits) R.string.lane_down_waits else R.string.lane_down_out)
}

@Composable
private fun LaneRow(id: String, name: String, note: String?, color: Color, chosen: String, onChoose: (String) -> Unit, first: Boolean = false, last: Boolean = false) {
    val on = id == chosen
    val ground by animateColorAsState(if (on) color else themeColor(androidx.cardview.R.attr.cardBackgroundColor), Moves.color(), label = "row")
    val tall by animateDpAsState(if (on) 84.dp else 66.dp, Moves.quick(), label = "tall")
    val top by animateDpAsState(if (on) 30.dp else if (first) 26.dp else 6.dp, Moves.quick(), label = "top")
    val bottom by animateDpAsState(if (on) 30.dp else if (last) 26.dp else 6.dp, Moves.quick(), label = "bottom")
    Row(
        Modifier.fillMaxWidth().heightIn(min = tall.coerceAtLeast(48.dp)).clip(RoundedCornerShape(top.coerceAtLeast(0.dp), top.coerceAtLeast(0.dp), bottom.coerceAtLeast(0.dp), bottom.coerceAtLeast(0.dp))).background(ground)
            .selectable(on, role = Role.RadioButton) { onChoose(id) }.testTag("lane_$id").padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically
    ) {
        Box(Modifier.size(16.dp, 40.dp).clip(CircleShape).background(if (on) Paint.Navy else color))
        Column(Modifier.weight(1f)) {
            Text(name, color = if (on) Paint.Navy else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (on) MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp) else MaterialTheme.typography.titleMedium)
            if (note != null) Text(note, color = if (on) Paint.Navy else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        if (on) Icon(LaneIcons.Check, null, Modifier.size(28.dp), tint = Paint.Navy)
    }
}
