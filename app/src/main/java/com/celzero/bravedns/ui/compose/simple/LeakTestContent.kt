/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.os.Build
import android.text.format.DateUtils
import androidx.compose.ui.platform.LocalContext
import com.celzero.bravedns.service.RouteWatch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.LeakTest
import com.celzero.bravedns.service.LeakTest.Verdict
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.ui.compose.lines.LineDot
import com.celzero.bravedns.ui.compose.themeColor

// closes the gap that Android 16 opened for all vpns, see mullvad.net/en/blog/2026/5/12/any-app-on-recent-android-versions-can-leak-certain-traffic
private const val CLOSE_GAP = "adb shell device_config put tethering close_quic_connection -1"

/**
 * [roads]: those that will be tested. [locked]: Android itself also holds back what is outside a
 * VPN. [gap]: this Android sends a last packet for any app, past every VPN. [watch]: what the
 * constant check has seen so far.
 */
@Composable
fun LeakTestContent(
    state: LeakTest.State, roads: List<Road>, running: Boolean, locked: Boolean, onRun: () -> Unit, onAndroidSettings: () -> Unit,
    gap: Boolean = Build.VERSION.SDK_INT >= 36, watch: RouteWatch.State = RouteWatch.State()
) {
    PlainScreen(R.string.mk_prove_title) {
        Quiet(stringResource(R.string.mk_prove_about))
        if (state is LeakTest.State.Done) Results(state.results)
        when {
            !running -> Quiet(stringResource(R.string.mk_prove_off))
            roads.isEmpty() -> Quiet(stringResource(R.string.mk_prove_none))
            state is LeakTest.State.Running -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text(stringResource(R.string.mk_prove_running, state.name), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            else -> MainButton(stringResource(if (state is LeakTest.State.Done) R.string.mk_prove_again else R.string.mk_prove_run), modifier = Modifier.testTag("prove_run"), onClick = onRun)
        }
        if (running) Watch(watch)
        PlainCard {
            Text(stringResource(R.string.mk_prove_limits), style = MaterialTheme.typography.titleSmall)
            Quiet(stringResource(if (locked) R.string.mk_prove_limits_locked else R.string.mk_prove_limits_open))
            if (!locked) TextButton(onAndroidSettings, Modifier.testTag("prove_android")) { Text(stringResource(R.string.mk_prove_android)) }
        }
        if (gap) PlainCard(Modifier.testTag("prove_gap")) {
            Text(stringResource(R.string.mk_prove_gap), style = MaterialTheme.typography.titleSmall)
            Quiet(stringResource(R.string.mk_prove_gap_about))
            SelectionContainer(Modifier.padding(top = 8.dp)) { Text(CLOSE_GAP, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        }
    }
}

/** The constant check: how many connections it compared, and those that went a wrong way. */
@Composable
private fun Watch(s: RouteWatch.State) {
    val context = LocalContext.current
    PlainCard(Modifier.testTag("watch")) {
        Text(stringResource(R.string.mk_watch_title), style = MaterialTheme.typography.titleSmall)
        val n = s.compared.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        when {
            s.wrong.isNotEmpty() -> {
                Text(stringResource(R.string.mk_watch_wrong), Modifier.testTag("watch_wrong"), color = themeColor(R.attr.accentBad))
                s.wrong.forEach { Quiet(DateUtils.formatDateTime(context, it.at, DateUtils.FORMAT_SHOW_TIME) + "  " + RouteWatch.say(context, it), Modifier.padding(top = 4.dp)) }
            }
            n == 0 -> Quiet(stringResource(R.string.mk_watch_none))
            else -> Quiet(pluralStringResource(R.plurals.mk_watch_fine, n, n, DateUtils.getRelativeTimeSpanString(s.since).toString()))
        }
        Quiet(stringResource(R.string.mk_watch_about), Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun Results(results: List<LeakTest.Result>) {
    val passed = results.count { it.passed }
    val good = passed == results.size
    val color = themeColor(if (good) R.attr.chipTextPositive else R.attr.accentBad)
    Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Badge(good, !good, color.copy(alpha = 0.18f), 64.dp) { Icon(if (good) LaneIcons.Shield else LaneIcons.Drop, null, Modifier.size(30.dp), tint = color) }
    Text(
        if (good) pluralStringResource(R.plurals.mk_prove_all, passed, passed) else stringResource(R.string.mk_prove_some, passed, results.size),
        Modifier.weight(1f).testTag("prove_result").semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.titleLarge, color = color
    )
    }
    Group { results.forEach { r ->
        PlainCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LineDot(r.road.id)
                Text(r.road.name, style = MaterialTheme.typography.titleMedium)
            }
            Quiet(stringResource(when {
                !r.silent -> R.string.mk_prove_answered
                r.worked -> R.string.mk_prove_silent
                else -> R.string.mk_prove_unclear
            }))
            Verdict.entries.forEach { v ->
                val names = r.checks.filter { it.verdict == v }.map { it.name }
                if (names.isEmpty()) return@forEach
                Text(stringResource(titleOf(v)), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall,
                    color = themeColor(if (v == Verdict.LEAKS) R.attr.accentBad else R.attr.primaryTextColor))
                Quiet(names.joinToString(", "))
            }
        }
    } }
}

private fun titleOf(v: Verdict): Int = when (v) {
    Verdict.WAITS -> R.string.mk_verdict_waits
    Verdict.LET_OUT -> R.string.mk_verdict_let_out
    Verdict.OTHER_VPN -> R.string.mk_verdict_other
    Verdict.LEAKS -> R.string.mk_verdict_leaks
}
