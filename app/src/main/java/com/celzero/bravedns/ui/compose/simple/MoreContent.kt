/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import com.celzero.bravedns.service.Preview
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Places
import com.celzero.bravedns.service.PlainWords
import com.celzero.bravedns.service.PlainWords.Verb
import com.celzero.bravedns.service.PlainWords.What
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.RulePacks
import com.celzero.bravedns.service.UpdateWatch
import com.celzero.bravedns.ui.compose.lines.LineDot
import com.celzero.bravedns.ui.compose.lines.roadName

/** A place in the app, with the words that people use for it. */
enum class Place(@StringRes val title: Int, @StringRes val words: Int) {
    BLOCKING(R.string.mk_find_lists, R.string.mk_find_lists_w),
    ROUTER(R.string.mk_find_router, R.string.mk_find_router_w),
    VPNS(R.string.mk_find_vpns, R.string.mk_find_vpns_w),
    LINES(R.string.mk_map_title, R.string.mk_find_lines_w),
    LEAKS(R.string.mk_prove_title, R.string.mk_find_leaks_w),
    WHY(R.string.mk_why_title, R.string.mk_find_why_w),
    PLACES(R.string.mk_places, R.string.mk_find_places_w),
    PACKS(R.string.mk_packs, R.string.mk_find_packs_w),
    UPDATES(R.string.mk_updates, R.string.mk_find_updates_w),
    GUESTS(R.string.mk_find_guests, R.string.mk_find_guests_w),
    DNS(R.string.mk_find_dns, R.string.mk_find_dns_w),
    APPS(R.string.mk_find_apps, R.string.mk_find_apps_w),
    FIREWALL(R.string.mk_find_firewall, R.string.mk_find_firewall_w),
    NETWORK(R.string.mk_find_network, R.string.mk_find_network_w),
    PROXY(R.string.mk_find_proxy, R.string.mk_find_proxy_w),
    CENSORSHIP(R.string.mk_find_censorship, R.string.mk_find_censorship_w),
    LOGS(R.string.mk_find_logs, R.string.mk_find_logs_w),
    LOOK(R.string.mk_find_look, R.string.mk_find_look_w),
    LAYERS(R.string.mk_layers_title, R.string.mk_layers_w),
    DAYS(R.string.mk_days_title, R.string.mk_days_w),
    MOVE(R.string.mk_rethink_title, R.string.mk_rethink_w);

    /** Trusted places are told apart by the names of their Wi-Fi. */
    val offered: Boolean get() = this != PLACES || BuildConfig.WIFI_NAMES

    companion object {
        /** What the screen lists before anyone types. */
        val FEATURED = listOf(LEAKS, DAYS, UPDATES, PLACES, PACKS).filter { it.offered }
    }
}

/** Places whose title or words start with what was typed. */
internal fun find(query: String, wordsOf: (Place) -> String): List<Place> {
    val asked = query.lowercase().split(Regex("\\s+")).filter { it.length > 1 }
    if (asked.isEmpty()) return emptyList()
    return Place.entries.filter { p ->
        val words = wordsOf(p).lowercase().split(Regex("[\\s,]+"))
        p.offered && asked.all { a -> words.any { it.startsWith(a) } }
    }
}

/** [versions]: whether new versions are told, null where the app does not look for them. */
@Composable
fun MoreContent(reading: PlainWords.Reading?, done: Boolean, map: RoadMap, weekly: Boolean, onType: (String) -> Unit, onDo: () -> Unit, onOpen: (Place) -> Unit, past: Map<PlainWords.Order, Preview.Effect> = emptyMap(), versions: Boolean? = null, onVersions: (Boolean) -> Unit = {}, onWeekly: (Boolean) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val words = Place.entries.associateWith { stringResource(it.title) + " " + stringResource(it.words) }
    PlainScreen(R.string.mk_more) {
        OutlinedTextField(text, { text = it; onType(it) }, Modifier.fillMaxWidth().testTag("more_text"), placeholder = { Text(stringResource(R.string.mk_more_hint)) },
            leadingIcon = { Icon(LaneIcons.Search, null) }, shape = RoundedCornerShape(28.dp),
            supportingText = { Text(stringResource(R.string.mk_more_example)) })
        val orders = reading?.orders.orEmpty()
        if (orders.isNotEmpty()) {
            PlainCard {
                orders.forEach { o ->
                    Text(say(o, map), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
                    past[o]?.takeIf { !done }?.let { Quiet(sayPast(o, it), Modifier.padding(bottom = 8.dp).testTag("words_past")) }
                }
                reading?.unclear?.forEach { Quiet(stringResource(R.string.mk_words_unclear, it)) }
                if (done) Text(stringResource(R.string.mk_words_done), Modifier.testTag("words_done"), color = com.celzero.bravedns.ui.compose.themeColor(R.attr.chipTextPositive))
                else Button(onDo, Modifier.padding(top = 8.dp).testTag("words_do")) { Text(stringResource(R.string.mk_words_do)) }
            }
        }
        val found = find(text) { words.getValue(it) }
        if (text.isNotBlank() && found.isEmpty() && orders.isEmpty()) Quiet(stringResource(R.string.mk_find_nothing), Modifier.testTag("find_nothing"))
        if (found.isNotEmpty()) Group { found.forEach { PlaceCard(it, onOpen) } }
        if (text.isBlank()) {
            Group { Place.FEATURED.forEach { PlaceCard(it, onOpen) } }
            Group {
                SwitchCard("weekly", R.string.mk_weekly_title, R.string.mk_weekly_about, weekly, onWeekly)
                if (versions != null) SwitchCard("versions", R.string.mk_version_title, R.string.mk_version_about, versions, onVersions)
            }
        }
    }
}

@Composable
fun SwitchCard(tag: String, @StringRes title: Int, @StringRes about: Int, on: Boolean, onTurn: (Boolean) -> Unit) {
    PlainCard {
        Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onTurn).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Quiet(stringResource(about))
            }
            Switch(on, null)
        }
    }
}

@Composable
private fun PlaceCard(p: Place, onOpen: (Place) -> Unit) {
    val about = when (p) {
        Place.LEAKS -> R.string.mk_prove_short
        Place.DAYS -> R.string.mk_days_short
        Place.UPDATES -> R.string.mk_updates_short
        Place.PLACES -> R.string.mk_places_short
        Place.PACKS -> R.string.mk_packs_short
        Place.LAYERS -> R.string.mk_layers_short
        else -> null
    }
    PlainCard(Modifier.testTag("place_$p"), { onOpen(p) }) {
        RowParts(p.icon, { Chevron() }) {
            Text(stringResource(p.title), style = MaterialTheme.typography.titleMedium)
            if (about != null) Quiet(stringResource(about))
        }
    }
}

private val Place.icon: ImageVector get() = when (this) {
    Place.LEAKS -> LaneIcons.Drop
    Place.DAYS -> LaneIcons.Days
    Place.UPDATES, Place.LOGS -> LaneIcons.Eye
    Place.PLACES -> LaneIcons.Pin
    Place.PACKS, Place.MOVE -> LaneIcons.Pack
    Place.LAYERS -> LaneIcons.Layers
    Place.DNS, Place.CENSORSHIP -> LaneIcons.Globe
    Place.APPS -> LaneIcons.Phone
    Place.FIREWALL -> LaneIcons.Shield
    Place.PROXY -> LaneIcons.Lock
    Place.NETWORK -> LaneIcons.Router
    else -> LaneIcons.Tune
}

/** What the order would have changed in the last 24 hours. */
@Composable
private fun sayPast(o: PlainWords.Order, e: Preview.Effect): String {
    if (e.times == 0) return stringResource(R.string.mk_past_none)
    val said = pluralStringResource(
        when (o.verb) {
            Verb.BLOCK -> R.plurals.mk_past_block
            Verb.ALLOW -> R.plurals.mk_past_allow
            Verb.SEND -> R.plurals.mk_past_send
        }, e.times, e.times)
    return if (o.what is What.App || e.apps < 2) said else said + " " + pluralStringResource(R.plurals.mk_past_apps, e.apps, e.apps)
}

@Composable
private fun say(o: PlainWords.Order, map: RoadMap): String {
    val what = when (val w = o.what) {
        is What.App -> w.app.name
        is What.Site -> if (w.names.size == 1) w.label else pluralStringResource(R.plurals.mk_words_sites, w.names.size, w.label, w.names.size)
    }
    val road = map.roads.find { it.id == o.road }
    return when {
        o.verb == Verb.BLOCK -> stringResource(R.string.mk_words_block, what)
        o.verb == Verb.ALLOW -> stringResource(R.string.mk_words_allow, what)
        road == null -> stringResource(R.string.mk_words_rest, what)
        else -> stringResource(R.string.mk_words_send, what, roadName(road))
    }
}

@Composable
fun UpdateWatchContent(report: UpdateWatch.Report?, logsOn: Boolean, onWhere: (Int) -> Unit) {
    PlainScreen(R.string.mk_updates) {
        Quiet(stringResource(R.string.mk_updates_about))
        when {
            !logsOn -> Quiet(stringResource(R.string.mk_updates_no_logs))
            report == null -> CircularProgressIndicator()
            report.news.isEmpty() -> Quiet(pluralStringResource(R.plurals.mk_updates_none, report.knownDays, report.knownDays), Modifier.testTag("updates_none"))
        }
        report?.news?.forEach { n ->
            PlainCard(Modifier.testTag("news_${n.app.uid}"), { onWhere(n.app.uid) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppIcon(n.app)
                    Column {
                        Text(n.app.name, style = MaterialTheme.typography.titleMedium)
                        Quiet(stringResource(R.string.mk_updated, DateUtils.getRelativeTimeSpanString(n.updatedAt, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()))
                    }
                }
                Text(pluralStringResource(R.plurals.mk_updates_new, n.companies.size, n.companies.size), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
                Quiet(n.companies.keys.joinToString(", "))
            }
        }
    }
}

interface PlacesActions {
    fun turn(on: Boolean, vpn: String, names: List<String>)
    fun askLocation()
    fun addVpn()
}

/** [current]: the Wi-Fi in use, when its name may be read. [mayRead]: the app may read those names. */
@Composable
fun PlacesContent(state: Places.State, current: String?, mayRead: Boolean, act: PlacesActions) {
    var typed by rememberSaveable { mutableStateOf("") }
    var names by remember(state.trusted) { mutableStateOf(state.trusted) }
    var vpn by remember(state.vpn) { mutableStateOf(state.vpn) }
    fun change(next: List<String>) {
        names = next
        if (state.on) vpn?.let { act.turn(next.isNotEmpty(), it, next) }
    }
    PlainScreen(R.string.mk_places) {
        Quiet(stringResource(R.string.mk_places_about))
        if (state.vpns.isEmpty()) {
            Quiet(stringResource(R.string.mk_map_no_vpn))
            Button(act::addVpn) { Text(stringResource(R.string.mk_add_vpn)) }
            return@PlainScreen
        }
        if (!mayRead) PlainCard {
            Quiet(stringResource(R.string.mk_places_location))
            Button(act::askLocation, Modifier.padding(top = 8.dp).testTag("places_location")) { Text(stringResource(R.string.mk_allow)) }
        }
        PlainCard {
            Text(stringResource(R.string.mk_places_trusted), style = MaterialTheme.typography.titleMedium)
            names.forEach { n ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n, Modifier.weight(1f))
                    TextButton({ change(names - n) }, Modifier.testTag("place_remove_$n")) { Text(stringResource(R.string.mk_remove_short)) }
                }
            }
            if (current != null && current !in names) {
                OutlinedButton({ change(names + current) }, Modifier.testTag("place_current")) { Text(stringResource(R.string.mk_places_add_current, current)) }
            }
            OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth().testTag("place_name"), singleLine = true, label = { Text(stringResource(R.string.mk_places_name)) },
                trailingIcon = { TextButton({ change((names + typed.trim()).distinct()); typed = "" }, enabled = typed.isNotBlank()) { Text(stringResource(R.string.mk_add)) } })
        }
        if (state.vpns.size > 1) PlainCard {
            Text(stringResource(R.string.mk_places_else), style = MaterialTheme.typography.titleMedium)
            state.vpns.forEach { v -> Answer("places_${v.id}", v.id == vpn, v.name, lead = { LineDot(v.id) }) { vpn = v.id; if (state.on) act.turn(true, v.id, names) } }
        }
        val chosen = vpn
        if (state.on) SideButton(stringResource(R.string.mk_places_off), modifier = Modifier.testTag("places_off")) { chosen?.let { act.turn(false, it, names) } }
        else Button({ chosen?.let { act.turn(true, it, names) } }, Modifier.fillMaxWidth().testTag("places_on"), enabled = names.isNotEmpty() && chosen != null) { Text(stringResource(R.string.mk_places_on)) }
        Quiet(stringResource(R.string.mk_places_own))
    }
}

interface PacksActions {
    fun apply(group: RulePacks.Group, road: String)
    fun scan()
    fun share()
}

/**
 * [pack]: one that was opened. [mine]: the user's own as a picture, or null when there is nothing
 * to give or it is too large for one. [banks]: those found on this phone. [names]: the names of
 * the installed apps by package. [applied]: the groups that were put on a line already.
 */
@Composable
fun PacksContent(
    map: RoadMap,
    pack: RulePacks.Pack?,
    banks: RulePacks.Group?,
    names: Map<String, String>,
    mine: ImageBitmap?,
    hasOwn: Boolean,
    applied: Set<RulePacks.Group>,
    act: PacksActions
) {
    var choosing by remember { mutableStateOf<RulePacks.Group?>(null) }
    PlainScreen(R.string.mk_packs) {
        if (pack != null) {
            Text(pack.name, style = MaterialTheme.typography.titleLarge)
            Quiet(stringResource(R.string.mk_packs_choose))
            Group { pack.groups.forEach { g -> GroupCard(g.line ?: stringResource(R.string.mk_outside), g, g in applied, names) { choosing = g } } }
        } else {
            Quiet(stringResource(R.string.mk_packs_about))
            if (banks != null) GroupCard(stringResource(R.string.mk_packs_banks), banks, banks in applied, names) { choosing = banks }
            Group {
                RulePacks.READY.forEach { (name, sites) ->
                    val g = RulePacks.Group(name, emptyList(), sites)
                    GroupCard(name, g, g in applied, names) { choosing = g }
                }
            }
            SideButton(stringResource(R.string.mk_packs_scan), modifier = Modifier.testTag("pack_scan"), onClick = act::scan)
            PlainCard {
                Text(stringResource(R.string.mk_packs_mine), style = MaterialTheme.typography.titleMedium)
                Quiet(stringResource(when {
                    !hasOwn -> R.string.mk_packs_mine_none
                    mine == null -> R.string.mk_packs_mine_large
                    else -> R.string.mk_packs_mine_about
                }))
                if (mine != null) Image(mine, stringResource(R.string.mk_packs_mine), Modifier.padding(vertical = 12.dp).size(260.dp).align(Alignment.CenterHorizontally))
                if (hasOwn) TextButton(act::share, Modifier.testTag("pack_share")) { Text(stringResource(R.string.mk_packs_share)) }
            }
        }
    }
    choosing?.let { g ->
        AlertDialog({ choosing = null }, { TextButton({ choosing = null }) { Text(stringResource(R.string.lbl_cancel)) } },
            title = { Text(stringResource(R.string.mk_move_title, g.line ?: stringResource(R.string.mk_outside))) },
            text = { Column { map.roads.forEach { r -> Answer("pack_on_${r.id}", false, roadName(r), lead = { LineDot(r.id) }) { choosing = null; act.apply(g, r.id) } } } })
    }
}

@Composable
private fun GroupCard(title: String, g: RulePacks.Group, applied: Boolean, names: Map<String, String>, onChoose: () -> Unit) {
    PlainCard(Modifier.testTag("pack_$title"), onChoose) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Quiet((g.apps.map { names[it] ?: it } + g.sites).joinToString(", "))
        Text(stringResource(if (applied) R.string.mk_packs_applied else R.string.mk_choose_line), Modifier.padding(top = 4.dp),
            color = com.celzero.bravedns.ui.compose.themeColor(if (applied) R.attr.chipTextPositive else R.attr.accentGood))
    }
}
