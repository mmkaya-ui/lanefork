/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.statistics

import com.celzero.bravedns.ui.compose.simple.InGroup
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.LastSeen
import com.celzero.bravedns.service.LastSeen.Seen
import com.celzero.bravedns.service.LogActivityState
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.ui.compose.chrome.homeNavigationClearance
import com.celzero.bravedns.ui.compose.chrome.pageInsets
import com.celzero.bravedns.ui.compose.lines.Lines
import com.celzero.bravedns.ui.compose.simple.*
import com.celzero.bravedns.ui.compose.themeColor
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import java.text.NumberFormat
import java.util.Date

/** One bar of the chart: what was held back and what went through in that time. */
internal data class Bar(val blocked: Long, val passed: Long)

/** [seen] is null until it was read for the first time. */
internal data class ActivityState(
    val blocked: Long = 0,
    val bars: List<Bar> = List(BARS) { Bar(0, 0) },
    val seen: List<Seen>? = null,
    val which: LastSeen.Which = LastSeen.Which.ALL,
    val logsOn: Boolean = true
)

internal const val BARS = 12

/** A day in [BARS] bars, the newest last. */
internal fun barsOf(wall: LogActivityState): List<Bar> =
    wall.intervals.chunked(wall.intervals.size / BARS).map { part -> Bar(part.sumOf { it.blocked.coerceAtLeast(0) }, part.sumOf { it.allowed.coerceAtLeast(0) }) }

internal interface ActivityActions {
    fun choose(which: LastSeen.Which)
    fun openApp(uid: Int)
    fun openStatistics()
    fun openLogs()
}

/** What the phone did today, and right now. */
@Composable
internal fun ActivityContent(state: ActivityState, act: ActivityActions) {
    Surface(color = themeColor(R.attr.background)) {
        LazyColumn(Modifier.fillMaxSize().pageInsets().testTag("activity"), contentPadding = PaddingValues(bottom = homeNavigationClearance(24.dp, 16.dp)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item { PageTitle(stringResource(R.string.nav_activity)) }
            item { Today(state) }
            item {
                Group(Modifier.padding(start = 16.dp, end = 16.dp, top = 9.dp)) {
                    MenuRow(stringResource(R.string.act_statistics), stringResource(R.string.act_statistics_note), rememberVectorPainter(LaneIcons.Pulse), Modifier.testTag("to_statistics"), help = false, onClick = act::openStatistics)
                    MenuRow(stringResource(R.string.act_logs), null, rememberVectorPainter(LaneIcons.Rules), Modifier.testTag("to_logs"), tile = Paint.TealTile, help = false, onClick = act::openLogs)
                }
            }
            item {
                ConnectedChoice(listOf(stringResource(R.string.act_all), stringResource(R.string.act_blocked), stringResource(R.string.act_lines)), state.which.ordinal,
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 17.dp, bottom = 9.dp), "seen") { act.choose(LastSeen.Which.entries[it]) }
            }
            when {
                !state.logsOn -> item { EmptyNote(LaneIcons.Eye, stringResource(R.string.act_no_logs)) }
                state.seen == null -> Unit
                state.seen.isEmpty() -> item { EmptyNote(LaneIcons.Pulse, stringResource(R.string.act_empty)) }
                else -> itemsIndexed(state.seen, key = { _, it -> "${it.uid} ${it.target} ${it.lane} ${it.why != null}" }) { i, it ->
                    InGroup(i == 0, i == state.seen.lastIndex, Modifier.padding(horizontal = 16.dp)) { SeenRow(it, act) }
                }
            }
        }
    }
}

@Composable
private fun Today(state: ActivityState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(32.dp)).background(themeColor(androidx.cardview.R.attr.cardBackgroundColor)).padding(22.dp)) {
        BigTitle(NumberFormat.getIntegerInstance().format(state.blocked), Modifier.testTag("blocked_today"))
        Text(stringResource(R.string.act_blocked_day), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        // the number above and the rows below say it in words
        Row(Modifier.fillMaxWidth().padding(top = 18.dp).height(104.dp).clearAndSetSemantics { }, Arrangement.spacedBy(6.dp), Alignment.Bottom) {
            val most = state.bars.maxOf { it.blocked + it.passed }.coerceAtLeast(1)
            state.bars.forEach { b ->
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    if (b.blocked + b.passed == 0L) Piece(MaterialTheme.colorScheme.outlineVariant, 0f)
                    if (b.blocked > 0) Piece(Paint.Red, b.blocked.toFloat() / most)
                    if (b.passed > 0) Piece(mainGround(), b.passed.toFloat() / most)
                }
            }
        }
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(18.dp)) {
            Key(Paint.Red, stringResource(R.string.act_blocked))
            Key(mainGround(), stringResource(R.string.act_passed))
        }
    }
}

private val TALLEST = 96.dp
private val LOWEST = 5.dp

@Composable
private fun Piece(color: Color, part: Float) {
    Box(Modifier.fillMaxWidth().height((TALLEST * part).coerceAtLeast(LOWEST)).clip(RoundedCornerShape(6.dp)).background(color))
}

@Composable
private fun Key(color: Color, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SeenRow(s: Seen, act: ActivityActions) {
    val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(s.at))
    PlainCard(onClick = if (s.uid != UID_EVERYBODY) ({ act.openApp(s.uid) }) else null) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(12.dp, 40.dp).background(if (s.why != null) Paint.Red else Lines.fillOf(s.lane), CircleShape))
            Column(Modifier.weight(1f)) {
                Text(s.app.ifEmpty { s.target }, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                if (s.app.isNotEmpty()) Text(if (s.times > 1) "${s.target}  ×${s.times}" else s.target, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = MaterialTheme.typography.bodyMedium)
                if (s.why != null) Text(reasonOf(LocalResources.current, s.why), color = themeColor(R.attr.accentBad), style = MaterialTheme.typography.bodyMedium)
                else Text(if (s.lane == Roads.OUTSIDE) stringResource(R.string.lane_direct) else s.laneName, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            Text(time, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
