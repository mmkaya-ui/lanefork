/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.content.res.Resources
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.FirewallRuleset
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.SiteNames
import com.celzero.bravedns.service.TimedRules
import com.celzero.bravedns.service.Culprit
import com.celzero.bravedns.service.WhyBlocked
import com.celzero.bravedns.service.WhyBlocked.AppItems
import com.celzero.bravedns.service.WhyBlocked.Cause
import com.celzero.bravedns.service.WhyBlocked.Item
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY

data class WhyState(
    val loading: Boolean = true,
    val running: Boolean = true,
    val logsOn: Boolean = true,
    val apps: List<AppItems> = emptyList(),
    val timed: List<TimedRules.Timed> = emptyList(),
    /** what was let through on this screen, as "uid target" */
    val allowed: Set<String> = emptySet(),
    /** apps with more than one thing that may be the cause */
    val findable: Set<Int> = emptySet(),
    val find: Culprit.Running? = null
)

interface WhyActions : FindActions {
    /** It worked on an earlier day: all settings as they were then. */
    fun openDays()
    fun find(app: AppItems)
    fun allow(app: AppItems, item: Item, forHour: Boolean)
    fun end(t: TimedRules.Timed)
    fun refresh()
    fun openApp(uid: Int)
    fun copy(text: String)
    fun chooseLine(site: String)
}

private const val FIRST = 6

@Composable
fun WhyContent(state: WhyState, now: Long, act: WhyActions) {
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    PlainScreen(R.string.mk_why_title) {
        if (state.find != null) {
            FindContent(state.find, act)
            return@PlainScreen
        }
        Quiet(stringResource(R.string.mk_why_about))
        state.timed.forEach { Timed(it, now, act) }
        when {
            !state.running -> Quiet(stringResource(R.string.mk_why_off), Modifier.testTag("why_off"))
            !state.logsOn -> Quiet(stringResource(R.string.mk_why_no_logs))
            state.loading -> CircularProgressIndicator()
            state.apps.isEmpty() -> Quiet(stringResource(R.string.mk_why_empty), Modifier.testTag("why_empty"))
        }
        // the app that was used last is most likely the one that does not work
        val shown = open ?: state.apps.firstOrNull()?.uid
        state.apps.forEach { app -> AppCard(app, app.uid == shown, state, act) { open = if (app.uid == shown) Int.MIN_VALUE else app.uid } }
        OutlinedButton(act::refresh, Modifier.fillMaxWidth().testTag("why_refresh")) { Text(stringResource(R.string.mk_look_again)) }
        TextButton(act::openDays, Modifier.fillMaxWidth().testTag("why_days")) { Text(stringResource(R.string.mk_days_why)) }
    }
}

@Composable
private fun Timed(t: TimedRules.Timed, now: Long, act: WhyActions) {
    PlainCard {
        Text(t.domain, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val minutes = ((t.until - now + DateUtils.MINUTE_IN_MILLIS - 1) / DateUtils.MINUTE_IN_MILLIS).toInt().coerceAtLeast(1)
            Quiet(pluralStringResource(R.plurals.mk_allowed_left, minutes, minutes), Modifier.weight(1f))
            TextButton({ act.end(t) }, Modifier.testTag("end_${t.domain}")) { Text(stringResource(R.string.mk_end_now)) }
        }
    }
}

@Composable
private fun AppCard(app: AppItems, open: Boolean, state: WhyState, act: WhyActions, onToggle: () -> Unit) {
    val name = app.name.ifEmpty { stringResource(R.string.mk_some_app) }
    PlainCard {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).testTag("why_app_${app.uid}"),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            AppIcon(RoadApp(app.uid, app.packageName, name))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Quiet(pluralStringResource(R.plurals.mk_held_back, app.items.size, app.items.size))
            }
            Text(if (open) "–" else "+", style = MaterialTheme.typography.titleLarge)
        }
        if (!open) return@PlainCard
        if (app.uid in state.findable) {
            FilledTonalButton({ act.find(app) }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("find_${app.uid}")) { Text(stringResource(R.string.mk_find_button)) }
        }
        var all by rememberSaveable(app.uid) { mutableStateOf(false) }
        app.items.take(if (all) Int.MAX_VALUE else FIRST).forEach { item ->
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ItemRow(app, item, "${app.uid} ${item.target}" in state.allowed, act)
        }
        if (!all && app.items.size > FIRST) TextButton({ all = true }) { Text(stringResource(R.string.mk_show_all, app.items.size)) }
        if (app.uid > 0) TextButton({ act.openApp(app.uid) }) { Text(stringResource(R.string.mk_app_rules)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemRow(app: AppItems, item: Item, isAllowed: Boolean, act: WhyActions) {
    var menu by remember { mutableStateOf(false) }
    val more = stringResource(R.string.mk_more_for, item.target)
    Box {
        // tap or hold, whichever someone tries first
        Column(Modifier.fillMaxWidth().combinedClickable(onClickLabel = more, onLongClick = { menu = true }) { menu = true }.testTag("target_${item.target}")) {
            Text(item.target, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyLarge)
            SiteNames.ownerOf(item.target)?.takeIf { item.isName }?.let { Quiet(it) }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.mk_copy)) }, { menu = false; act.copy(item.target) }, Modifier.testTag("copy_${item.target}"))
            if (item.isName) DropdownMenuItem({ Text(stringResource(R.string.mk_choose_line)) }, { menu = false; act.chooseLine(item.target) }, Modifier.testTag("line_${item.target}"))
        }
    }
    Quiet(reasonOf(LocalResources.current, item) + if (item.times > 1) " " + stringResource(R.string.mk_times, item.times) else "")
    if (isAllowed) {
        Text(stringResource(R.string.mk_allowed_now), Modifier.padding(vertical = 8.dp).testTag("allowed_${item.target}"),
            color = com.celzero.bravedns.ui.compose.themeColor(R.attr.chipTextPositive))
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (WhyBlocked.canAllow(app.uid, item, true)) {
            FilledTonalButton({ act.allow(app, item, true) }, Modifier.testTag("hour_${item.target}")) { Text(stringResource(R.string.mk_allow_hour)) }
        }
        if (WhyBlocked.canAllow(app.uid, item, false)) {
            TextButton({ act.allow(app, item, false) }, Modifier.testTag("always_${item.target}")) {
                Text(stringResource(if (item.cause == Cause.VPN) R.string.mk_let_outside else R.string.mk_allow_always))
            }
        }
    }
}

/** Why, in the words of someone who did not build the app. */
internal fun reasonOf(r: Resources, item: Item): String = when (item.cause) {
    Cause.LIST -> {
        // lists are stored as "name:group,name:group"
        val lists = item.detail.split(",").map { it.substringBefore(':').trim() }.filter { it.isNotEmpty() }.distinct()
        if (lists.isEmpty()) r.getString(R.string.mk_because_list_unknown) else r.getString(R.string.mk_because_list, lists.joinToString(", "))
    }
    Cause.SERVER -> r.getString(R.string.mk_because_server)
    Cause.RULE -> r.getString(R.string.mk_because_rule)
    Cause.APP -> r.getString(R.string.mk_because_app)
    Cause.SETTING -> {
        val rule = FirewallRuleset.entries.find { it.id == item.detail }
        if (rule == null) r.getString(R.string.mk_because_setting_unknown) else r.getString(R.string.mk_because_setting, r.getString(rule.title))
    }
    Cause.VPN -> r.getString(R.string.mk_because_vpn)
    Cause.NETWORK -> r.getString(R.string.mk_because_network)
}

internal fun keyOf(uid: Int, item: Item) = "$uid ${item.target}"

internal val AppItems.isKnown: Boolean get() = uid != UID_EVERYBODY
