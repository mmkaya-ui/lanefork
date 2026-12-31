/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.dns

import androidx.compose.ui.semantics.onClick
import com.celzero.bravedns.ui.compose.simple.AddressKeyboard
import com.celzero.bravedns.ui.compose.simple.Chevron
import com.celzero.bravedns.ui.compose.simple.MainButton
import com.celzero.bravedns.ui.compose.simple.PlainCard
import com.celzero.bravedns.ui.compose.simple.SideButton
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.BlocklistCatalog
import com.celzero.bravedns.service.BlocklistGroup
import com.celzero.bravedns.service.BlocklistSource
import com.celzero.bravedns.service.Blocklists
import com.celzero.bravedns.ui.compose.themeColor
import java.text.NumberFormat

interface BlocklistActions {
    fun turnOn(id: String, optimized: Boolean)
    fun turnOff(id: String)
    fun pause(paused: Boolean)
    fun updateNow()
    fun updateEvery(days: Int)
    fun addOwn(name: String, url: String): Boolean
    /** The lists that have this name, or an empty list. */
    fun check(name: String): List<String>
    fun open(page: String)
}

@Composable
fun BlocklistsContent(state: Blocklists.State, updateDays: Int, act: BlocklistActions) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val chosen = state.choices.associateBy { it.id }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding().testTag("bl_lists"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(stringResource(R.string.bl_title), Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.bl_intro), Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            item { if (chosen.isEmpty()) Recommended(act) else Status(state, updateDays, act) }
            BlocklistGroup.entries.filter { it != BlocklistGroup.OWN && BlocklistCatalog.offers(it) }.forEach { group ->
                val lists = BlocklistCatalog.all.filter { it.group == group }
                item(group.name) {
                    GroupHeader(group, lists.count { it.id in chosen }, open == group.name) { open = if (open == group.name) null else group.name }
                }
                if (open == group.name) {
                    items(lists, { it.id }) { l -> ListRow(l, chosen[l.id], state.lists[l.id], act) }
                }
            }
            if (BlocklistCatalog.offers(BlocklistGroup.OWN)) item { OwnLists(state, act) }
            if (chosen.isNotEmpty()) item { CheckName(act) }
            item { Credits(act) }
        }
    }
}

@Composable
private fun Recommended(act: BlocklistActions) {
    PlainCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.bl_start_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.bl_start_text), style = MaterialTheme.typography.bodyMedium)
            MainButton(stringResource(R.string.bl_start_button), modifier = Modifier.padding(top = 8.dp).testTag("bl_start")) { act.turnOn(BlocklistCatalog.RECOMMENDED, true) }
        }
    }
}

@Composable
private fun Status(state: Blocklists.State, updateDays: Int, act: BlocklistActions) {
    val busy = state.lists.values.any { it.busy }
    val used = state.choices.sumOf { state.lists[it.id]?.used ?: 0 }
    PlainCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().toggleable(state.on, role = Role.Switch) { act.pause(!it) }.testTag("bl_on"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(if (state.on) R.string.bl_on else R.string.bl_paused), style = MaterialTheme.typography.titleMedium)
                    val n = state.choices.size
                    Text(pluralStringResource(R.plurals.bl_count, n, n, number(used)), style = MaterialTheme.typography.bodyMedium)
                }
                Switch(state.on, null)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("bl_busy"))
            Text(stringResource(R.string.bl_update_every), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UPDATE_CHOICES.forEach { (days, label) ->
                    FilterChip(updateDays == days, { act.updateEvery(days) }, { Text(stringResource(label)) }, Modifier.testTag("bl_days_$days"))
                }
            }
            Text(stringResource(R.string.bl_update_hint), style = MaterialTheme.typography.bodySmall)
            SideButton(stringResource(R.string.bl_update_now), modifier = Modifier.testTag("bl_update"), enabled = !busy, onClick = act::updateNow)
        }
    }
}

private val UPDATE_CHOICES = listOf(1 to R.string.bl_daily, 7 to R.string.bl_weekly, 30 to R.string.bl_monthly, 0 to R.string.bl_never)

@Composable
private fun GroupHeader(group: BlocklistGroup, on: Int, open: Boolean, toggle: () -> Unit) {
    val action = stringResource(if (open) R.string.bl_hide_lists else R.string.bl_show_lists)
    PlainCard(Modifier.semantics { onClick(action) { toggle(); true } }.testTag("bl_group_${group.name}"), toggle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(group.title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (on > 0) Text(stringResource(R.string.bl_group_on, on), Modifier.padding(end = 8.dp), color = themeColor(R.attr.accentGood), style = MaterialTheme.typography.labelLarge)
            Chevron(open)
        }
        Text(stringResource(group.hint), Modifier.padding(top = 2.dp, end = 28.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ListRow(l: BlocklistSource, choice: Blocklists.Choice?, s: Blocklists.ListState?, act: BlocklistActions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().toggleable(choice != null, role = Role.Switch) { if (it) act.turnOn(l.id, l.ranked) else act.turnOff(l.id) }
                .testTag("bl_${l.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                val optimized = if (choice?.optimized == true) " " + stringResource(R.string.bl_optimized) else ""
                Text(l.name + optimized, fontWeight = if (choice != null) FontWeight.Bold else null)
                Text(stringResource(l.about), style = MaterialTheme.typography.bodySmall)
                Text(sizeOf(l, choice, s), style = MaterialTheme.typography.bodySmall)
            }
            Switch(choice != null, null)
        }
        if (choice != null && l.ranked) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(choice.optimized, { act.turnOn(l.id, true) }, { Text(stringResource(R.string.bl_optimized)) }, Modifier.testTag("bl_opt_${l.id}"))
                FilterChip(!choice.optimized, { act.turnOn(l.id, false) }, { Text(stringResource(R.string.bl_full)) }, Modifier.testTag("bl_full_${l.id}"))
            }
        }
        if (choice != null) Progress(s)
    }
}

@Composable
private fun sizeOf(l: BlocklistSource, choice: Blocklists.Choice?, s: Blocklists.ListState?): String {
    if (choice == null || s == null || s.used == 0) return stringResource(R.string.bl_size_about, number(l.entries))
    if (choice.optimized) return stringResource(R.string.bl_size_optimized, number(s.used), number(s.entries))
    return stringResource(R.string.bl_size, number(s.used))
}

@Composable
private fun Progress(s: Blocklists.ListState?) {
    val small = MaterialTheme.typography.bodySmall
    when {
        s == null || s.busy -> Text(stringResource(R.string.bl_downloading), style = small)
        s.problem != null -> Text(stringResource(problemText(s.problem)), Modifier.testTag("bl_problem"), color = themeColor(R.attr.accentBad), style = small)
        s.updatedAt > 0 ->
            Text(
                stringResource(R.string.bl_updated, DateUtils.getRelativeTimeSpanString(s.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()),
                style = small
            )
        else -> Text(stringResource(R.string.bl_waiting), style = small)
    }
}

@StringRes
private fun problemText(p: Blocklists.Problem) =
    when (p) {
        Blocklists.Problem.NETWORK -> R.string.bl_err_network
        Blocklists.Problem.SERVER -> R.string.bl_err_server
        Blocklists.Problem.EMPTY -> R.string.bl_err_empty
        Blocklists.Problem.TOO_LONG -> R.string.bl_err_long
    }

@Composable
private fun OwnLists(state: Blocklists.State, act: BlocklistActions) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.bl_group_own), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.bl_group_own_hint), style = MaterialTheme.typography.bodySmall)
        state.choices.filter { it.url.isNotEmpty() }.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, fontWeight = FontWeight.Bold)
                    Text(c.url, style = MaterialTheme.typography.bodySmall)
                    state.lists[c.id]?.takeIf { it.used > 0 }?.let { Text(stringResource(R.string.bl_size, number(it.used)), style = MaterialTheme.typography.bodySmall) }
                    Progress(state.lists[c.id])
                }
                TextButton({ act.turnOff(c.id) }) { Text(stringResource(R.string.lbl_delete)) }
            }
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("bl_own_name"), label = { Text(stringResource(R.string.bl_own_name)) }, singleLine = true)
        OutlinedTextField(
            url, { url = it; wrong = false }, Modifier.fillMaxWidth().testTag("bl_own_url"),
            label = { Text(stringResource(R.string.bl_own_url)) }, singleLine = true, isError = wrong, keyboardOptions = AddressKeyboard,
            supportingText = if (wrong) { { Text(stringResource(R.string.bl_own_url_wrong)) } } else null
        )
        OutlinedButton(
            {
                if (act.addOwn(name, url)) {
                    name = ""
                    url = ""
                } else wrong = true
            },
            Modifier.testTag("bl_own_add"), enabled = url.isNotBlank()
        ) { Text(stringResource(R.string.bl_own_add)) }
    }
}

@Composable
private fun CheckName(act: BlocklistActions) {
    var name by rememberSaveable { mutableStateOf("") }
    val found = remember(name) { if (name.contains('.')) act.check(name.trim()) else null }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.bl_check_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("bl_check"), label = { Text(stringResource(R.string.bl_check_hint)) }, singleLine = true, keyboardOptions = AddressKeyboard)
        if (found != null) {
            Text(
                if (found.isEmpty()) stringResource(R.string.bl_check_free) else stringResource(R.string.bl_check_blocked, found.joinToString(", ")),
                Modifier.testTag("bl_check_result")
            )
        }
    }
}

@Composable
private fun Credits(act: BlocklistActions) {
    Column {
        Text(stringResource(R.string.bl_credits_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.bl_credits_text), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        BlocklistCatalog.makers.forEach { m ->
            TextButton({ act.open(m.page) }) { Text("${m.label} · ${m.licence}") }
        }
    }
}

private fun number(n: Int) = NumberFormat.getIntegerInstance().format(n)
