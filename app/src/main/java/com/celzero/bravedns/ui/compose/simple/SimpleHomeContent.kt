/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalConfiguration
import com.celzero.bravedns.ui.compose.SoftDialogWindow
import com.celzero.bravedns.ui.compose.chrome.homeNavigationClearance
import com.celzero.bravedns.ui.compose.chrome.underTheClock
import com.celzero.bravedns.ui.compose.lines.darkClock
import com.celzero.bravedns.ui.compose.lines.LaneHero
import com.celzero.bravedns.ui.compose.lines.HeroButton
import com.celzero.bravedns.ui.compose.lines.stationsOf
import androidx.compose.foundation.layout.width
import com.celzero.bravedns.service.Preview
import com.celzero.bravedns.ui.compose.lines.MoveDialog
import com.celzero.bravedns.ui.compose.lines.Moving
import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.service.SimpleMode.Blocking
import com.celzero.bravedns.service.SimpleMode.VpnFor
import com.celzero.bravedns.ui.compose.lines.LineDot
import com.celzero.bravedns.ui.compose.lines.Points
import com.celzero.bravedns.ui.compose.lines.lineColor
import com.celzero.bravedns.ui.compose.themeColor

interface SimpleActions {
    fun pause(minutes: Int)
    /** Shows what happens to a connection, step by step. */
    fun openLayers()
    /** Shows the page of the newer version, or puts it off until the next one. */
    fun newVersion(yes: Boolean)
    /** Shows how to take over from Rethink, or never offers it again. */
    fun moveIn(yes: Boolean)
    fun startOrStop()
    fun setBlocking(level: Blocking)
    fun setVpnFor(what: VpnFor, vpn: String?)
    fun setStopOnDrop(stop: Boolean)
    fun setRouterFilter(on: Boolean)
    /** [road] is null for "with everything else". */
    fun moveApps(uids: Set<Int>, road: String?)
    fun moveSite(site: String, road: String?): Boolean
    fun addVpn()
    fun changeServer(road: String)
    fun openMap()
    fun openWhy()
    fun openAdvanced()
    fun openMore()
}

/**
 * [router]: address of the router's DNS server, if one was found that answers.
 * [suggestions]: installed apps that often refuse to work over a VPN.
 */
@Composable
fun SimpleHomeContent(
    state: SimpleMode.State,
    running: Boolean,
    apps: List<RoadApp>,
    suggestions: List<RoadApp>,
    router: String?,
    act: SimpleActions,
    /** Rethink is on this phone, and nobody has said yet whether to take over from it */
    fromRethink: Boolean = false,
    /** a newer version, see NewVersion */
    newer: String? = null
) {
    var open by rememberSaveable { mutableStateOf("") }
    fun toggle(card: String) { open = if (open == card) "" else card }
    val hero: @Composable (Boolean) -> Unit = { beside -> Hero(state, running, act, beside) }
    val rest: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = homeNavigationClearance(24.dp, 12.dp)), Arrangement.spacedBy(12.dp)) {
            Actions(running, act)
            if (newer != null) NewVersionCard(newer, act::newVersion)
            if (fromRethink) {
                PlainCard(Modifier.testTag("move_card")) {
                    Text(stringResource(R.string.mk_rethink_here), style = MaterialTheme.typography.titleMedium)
                    Quiet(stringResource(R.string.mk_rethink_here_about))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ act.moveIn(true) }, Modifier.testTag("move_yes")) { Text(stringResource(R.string.mk_rethink_yes)) }
                        TextButton({ act.moveIn(false) }, Modifier.testTag("move_no")) { Text(stringResource(R.string.mk_rethink_no)) }
                    }
                }
            }
            if (state.extras > 0) Extras(state.extras, act)
            Group(title = stringResource(R.string.mk_group_choices)) {
                Choice("blocking", LaneIcons.Shield, tileColor(), R.string.mk_q_block, blockingName(state.blocking), open, ::toggle) {
                    Blocking.entries.forEach { level ->
                        Answer("block_$level", state.blocking == level, blockingName(level), stringResource(blockingAbout(level))) { act.setBlocking(level) }
                    }
                    Quiet(stringResource(R.string.mk_block_source), Modifier.padding(top = 8.dp))
                }
                Choice("vpn", LaneIcons.Lock, Paint.TealTile, R.string.mk_q_vpn, vpnSummary(state), open, ::toggle) { VpnChoice(state, apps, act) }
                Choice("outside", LaneIcons.Outside, Paint.OrangeTile, R.string.mk_q_outside, outsideSummary(state), open, ::toggle) { OutsideChoice(state, apps, suggestions, act) }
                if (router != null || state.routerFilter) {
                    Choice("router", LaneIcons.Router, Paint.AmberTile, R.string.mk_q_router, stringResource(if (state.routerFilter) R.string.mk_yes else R.string.mk_no), open, ::toggle) {
                        Answer("router_yes", state.routerFilter, stringResource(R.string.mk_yes), if (router != null) stringResource(R.string.mk_router_yes, router) else stringResource(R.string.mk_router_yes_plain)) { act.setRouterFilter(true) }
                        Answer("router_no", !state.routerFilter, stringResource(R.string.mk_no), stringResource(R.string.mk_router_no)) { act.setRouterFilter(false) }
                    }
                }
                if (state.map.vpns.isNotEmpty()) {
                    Choice("drop", LaneIcons.Broken, Paint.RedTile, R.string.mk_q_drop, stringResource(if (state.stopOnDrop) R.string.mk_drop_stop else R.string.mk_drop_go), open, ::toggle) {
                        Answer("drop_stop", state.stopOnDrop, stringResource(R.string.mk_drop_stop), stringResource(R.string.mk_drop_stop_about)) { act.setStopOnDrop(true) }
                        Answer("drop_go", !state.stopOnDrop, stringResource(R.string.mk_drop_go), stringResource(R.string.mk_drop_go_about)) { act.setStopOnDrop(false) }
                    }
                }
            }
            Group(title = stringResource(R.string.mk_group_ways)) {
                if (state.map.vpns.isNotEmpty()) Way("route_map", LaneIcons.Lines, R.string.mk_map_title, R.string.mk_map_about, act::openMap)
                Way("layers", LaneIcons.Layers, R.string.mk_layers_title, R.string.mk_layers_short, act::openLayers)
                Way("why", LaneIcons.Help, R.string.mk_why_button, R.string.mk_why_short, act::openWhy)
                Way("to_advanced", LaneIcons.Tune, R.string.mk_advanced, R.string.set_detailed_note, act::openAdvanced)
            }
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = themeColor(R.attr.primaryTextColor)) {
        // on a tablet or a phone on its side, what is happening stays in view beside what can be chosen
        if (LocalConfiguration.current.screenWidthDp >= 600) Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) { hero(true) }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).underTheClock()) { rest() }
        } else Column(Modifier.fillMaxSize().darkClock().verticalScroll(rememberScrollState())) {
            hero(false)
            rest()
        }
    }
}

@Composable
private fun Way(tag: String, icon: ImageVector, title: Int, about: Int, onClick: () -> Unit) {
    PlainCard(Modifier.testTag(tag), onClick) {
        RowParts(icon, { Chevron() }, tile = Paint.GreyTile) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Quiet(stringResource(about))
        }
    }
}

/** The words of the top: how things stand, in a few of them, and what else is known. */
internal class Said(val title: String, val note: String, val color: Color)

internal fun saidOf(r: Resources, s: SimpleMode.State, running: Boolean): Said {
    val status = statusOf(r, s, running, roads = false)
    val down = if (running) s.map.vpns.filter { it.state == Road.State.DOWN } else emptyList()
    return when {
        !running -> Said(r.getString(R.string.hero_off), status.body, Paint.Amber)
        status.alarm -> Said(r.getQuantityString(R.plurals.hero_down, down.size, down.size), status.head + ". " + status.body, Paint.Red)
        down.isNotEmpty() -> Said(r.getQuantityString(R.plurals.hero_down, down.size, down.size), down.joinToString(" ") { r.getString(R.string.mk_status_down, it.name) + "." }, Paint.Red)
        s.blocking == Blocking.OFF && (s.road == null || s.vpnFor == VpnFor.NOTHING) -> Said(r.getString(R.string.hero_plain), status.body, Color.White)
        else -> Said(r.getString(R.string.hero_on), status.body, Color.White)
    }
}

@Composable
private fun Hero(state: SimpleMode.State, running: Boolean, act: SimpleActions, beside: Boolean) {
    val said = saidOf(LocalResources.current, state, running)
    LaneHero(said.title, said.note, stationsOf(state.map, running, stringResource(R.string.mk_road_off)), if (beside) Modifier.fillMaxHeight() else Modifier, said.color, beside,
        top = { HeroButton(LaneIcons.Search, stringResource(R.string.mk_more), "to_more", act::openMore) }, onStation = { act.openMap() })
}

/** How long a pause can be, in minutes. The first is what most want. */
private val PAUSES = listOf(5, 15, 30, 60)

@Composable
private fun Actions(running: Boolean, act: SimpleActions) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (!running) ConnectedButtons(ButtonPart(stringResource(R.string.mk_start), LaneIcons.Power, "start_stop", act::startOrStop))
    // most who press "stop" want it off for a moment only, and then forget to start it again
    else ConnectedButtons(ButtonPart(stringResource(R.string.mk_pause_15), LaneIcons.Pause, "pause") { act.pause(15) }, others = listOf(
        ButtonPart(stringResource(R.string.pause_choose), LaneIcons.Down, "pause_choose") { choosing = true },
        ButtonPart(stringResource(R.string.mk_stop), LaneIcons.Power, "start_stop", act::startOrStop)))
    if (choosing) AlertDialog({ choosing = false }, confirmButton = {}, dismissButton = { TextButton({ choosing = false }) { Text(stringResource(R.string.lbl_cancel)) } },
        title = { Text(stringResource(R.string.pause_how_long)) },
        text = {
            SoftDialogWindow()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PAUSES.forEach { m ->
                    SideButton(pluralStringResource(R.plurals.pause_minutes, m, m), modifier = Modifier.testTag("pause_$m")) { choosing = false; act.pause(m) }
                }
            }
        })
}

internal data class Status(val head: String, val body: String, val alarm: Boolean = false)

/** What is going on, in one or two short sentences that hold only what is known. [roads]: also where things go. */
internal fun statusOf(r: Resources, s: SimpleMode.State, running: Boolean, roads: Boolean = true): Status {
    if (!running) return Status(r.getString(R.string.mk_status_off), r.getString(R.string.mk_status_off_about))
    val road = s.road?.takeIf { s.vpnFor != VpnFor.NOTHING }
    if (road != null && road.state == Road.State.DOWN) {
        return Status(r.getString(R.string.mk_status_down, road.name),
            r.getString(if (road.waits) R.string.mk_road_down_waits_long else R.string.mk_road_down_out_long), alarm = true)
    }
    val said = mutableListOf<String>()
    val blocked = s.blockedToday
    if (blocked != null && s.blocking != Blocking.OFF) said += r.getQuantityString(R.plurals.mk_status_blocked, blocked, blocked)
    if (s.blocking == Blocking.OFF) said += r.getString(R.string.mk_status_not_blocking)
    if (road != null) {
        if (roads) if (s.vpnFor == VpnFor.EVERYTHING) {
            val out = (s.map.outside?.apps?.size ?: 0) + (s.map.outside?.sites?.size ?: 0)
            said += if (out == 0) r.getString(R.string.mk_status_all, road.name) else r.getQuantityString(R.plurals.mk_status_all_except, out, road.name, out)
        } else {
            val n = road.apps.size
            said += if (n == 0) r.getString(R.string.mk_status_chosen_none, road.name) else r.getQuantityString(R.plurals.mk_status_chosen, n, n, road.name)
        }
        if (road.state == Road.State.STARTING) said += r.getString(R.string.mk_status_connecting, road.name)
    }
    // with nothing blocked and no vpn there is nothing that protects
    val head = if (s.blocking == Blocking.OFF && road == null) R.string.mk_status_plain else R.string.mk_status_on
    return Status(r.getString(head), said.joinToString(" "))
}

@Composable
internal fun NewVersionCard(version: String, onAnswer: (Boolean) -> Unit) {
    PlainCard(Modifier.testTag("version_card")) {
        Text(stringResource(R.string.mk_version_out, version), style = MaterialTheme.typography.titleMedium)
        Quiet(stringResource(R.string.mk_version_have, BuildConfig.VERSION_NAME))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ onAnswer(true) }, Modifier.testTag("version_yes")) { Text(stringResource(R.string.mk_version_see)) }
            TextButton({ onAnswer(false) }, Modifier.testTag("version_no")) { Text(stringResource(R.string.mk_version_later)) }
        }
    }
}

@Composable
private fun Extras(n: Int, act: SimpleActions) {
    PlainCard(Modifier.testTag("extras"), act::openAdvanced) {
        RowParts(LaneIcons.Tune, { Chevron() }) {
            Text(pluralStringResource(R.plurals.mk_extras, n, n), style = MaterialTheme.typography.titleMedium)
            Quiet(stringResource(R.string.mk_extras_about))
        }
    }
}

@Composable
private fun Choice(id: String, icon: ImageVector, tile: Color, title: Int, now: String, open: String, onToggle: (String) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val isOpen = open == id
    val said = stringResource(if (isOpen) R.string.mk_is_open else R.string.mk_is_closed)
    PlainCard {
        RowParts(icon, { Chevron(isOpen) }, Modifier.clickable(role = Role.Button) { onToggle(id) }.semantics { stateDescription = said }.testTag("choice_$id"), tile) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            if (now.isNotEmpty()) Quiet(now)
        }
        AnimatedVisibility(isOpen) { Column(Modifier.padding(top = 8.dp), content = content) }
    }
}

@Composable
private fun blockingName(level: Blocking?): String = stringResource(
    when (level) {
        null -> R.string.mk_block_own
        Blocking.OFF -> R.string.mk_block_off
        Blocking.LIGHT -> R.string.mk_block_light
        Blocking.BALANCED -> R.string.mk_block_balanced
        Blocking.STRICT -> R.string.mk_block_strict
    }
)

private fun blockingAbout(level: Blocking): Int = when (level) {
    Blocking.OFF -> R.string.mk_block_off_about
    Blocking.LIGHT -> R.string.mk_block_light_about
    Blocking.BALANCED -> R.string.mk_block_balanced_about
    Blocking.STRICT -> R.string.mk_block_strict_about
}

@Composable
private fun vpnSummary(state: SimpleMode.State): String {
    val name = state.road?.name.orEmpty()
    return when {
        state.map.vpns.isEmpty() -> stringResource(R.string.mk_vpn_none_yet)
        state.vpnFor == VpnFor.NOTHING -> stringResource(R.string.mk_vpn_nothing)
        state.vpnFor == VpnFor.EVERYTHING -> stringResource(R.string.mk_vpn_now_all, name)
        else -> pluralStringResource(R.plurals.mk_vpn_now_chosen, state.road?.apps?.size ?: 0, state.road?.apps?.size ?: 0, name)
    }
}

@Composable
private fun ColumnScope.VpnChoice(state: SimpleMode.State, apps: List<RoadApp>, act: SimpleActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    if (state.map.vpns.isEmpty()) {
        Quiet(stringResource(R.string.mk_vpn_about))
        Button(act::addVpn, Modifier.padding(top = 8.dp).testTag("add_vpn")) { Text(stringResource(R.string.mk_add_vpn)) }
        return
    }
    Answer("vpn_nothing", state.vpnFor == VpnFor.NOTHING, stringResource(R.string.mk_vpn_nothing)) { act.setVpnFor(VpnFor.NOTHING, null) }
    Answer("vpn_all", state.vpnFor == VpnFor.EVERYTHING, stringResource(R.string.mk_vpn_all)) { act.setVpnFor(VpnFor.EVERYTHING, state.vpn) }
    Answer("vpn_chosen", state.vpnFor == VpnFor.CHOSEN, stringResource(R.string.mk_vpn_chosen)) {
        act.setVpnFor(VpnFor.CHOSEN, state.vpn)
        if (state.road?.apps.isNullOrEmpty()) picking = true
    }
    if (state.vpnFor == VpnFor.CHOSEN) {
        TextButton({ picking = true }, Modifier.testTag("pick_apps")) { Text(stringResource(R.string.mk_choose_apps)) }
    }
    if (state.map.vpns.size > 1 && state.vpnFor != VpnFor.NOTHING) {
        Text(stringResource(R.string.mk_which_vpn), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
        state.map.vpns.forEach { v ->
            Answer("vpn_${v.id}", v.id == state.vpn, v.name, lead = { LineDot(v.id) }) { act.setVpnFor(state.vpnFor, v.id) }
        }
    }
    val movable = state.road?.takeIf { state.movable }
    if (movable != null) {
        TextButton({ act.changeServer(movable.id) }, Modifier.testTag("change_server")) { Text(stringResource(R.string.srv_change_of, movable.name)) }
    }
    TextButton(act::addVpn, Modifier.testTag("add_vpn")) { Text(stringResource(R.string.mk_manage_vpns)) }

    val road = state.road
    if (picking && road != null) {
        AppPicker(stringResource(R.string.mk_add_apps_to, road.name), apps, road.apps.map { it.uid }.toSet(), { picking = false }) { ticked ->
            val had = road.apps.map { it.uid }.toSet()
            picking = false
            sendChanges(had, ticked, road.id, act::moveApps)
        }
    }
}

@Composable
private fun outsideSummary(state: SimpleMode.State): String {
    val road = state.map.outside ?: return stringResource(R.string.mk_outside_none)
    val names = road.apps.map { it.name } + road.sites
    if (names.isEmpty()) return stringResource(R.string.mk_outside_none)
    val more = names.size - 3
    return names.take(3).joinToString(", ") + if (more > 0) " +$more" else ""
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.OutsideChoice(state: SimpleMode.State, apps: List<RoadApp>, suggestions: List<RoadApp>, act: SimpleActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val road = state.map.outside
    val had = road?.apps.orEmpty().map { it.uid }.toSet()
    Quiet(stringResource(R.string.mk_outside_about))
    val removes = stringResource(R.string.mk_remove)
    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
        road?.apps.orEmpty().forEach { a ->
            InputChip(true, { act.moveApps(setOf(a.uid), null) }, { Text(a.name) }, Modifier.testTag("out_${a.uid}"), avatar = { AppIcon(a, 20.dp) },
                trailingIcon = { Text("×", Modifier.semantics { stateDescription = removes }) })
        }
        road?.sites.orEmpty().forEach { s ->
            InputChip(true, { act.moveSite(s, null) }, { Text(s) }, Modifier.testTag("out_$s"),
                trailingIcon = { Text("×", Modifier.semantics { stateDescription = removes }) })
        }
    }
    val offer = suggestions.filter { it.uid !in had }.take(4)
    if (offer.isNotEmpty()) {
        Text(stringResource(R.string.mk_suggestions), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            offer.forEach { a ->
                SuggestionChip({ act.moveApps(setOf(a.uid), Roads.OUTSIDE) }, { Text(a.name) }, Modifier.testTag("offer_${a.uid}"), icon = { AppIcon(a, 20.dp) })
            }
        }
    }
    FlowRow {
        TextButton({ picking = true }, Modifier.testTag("out_apps")) { Text(stringResource(R.string.mk_add_apps)) }
        TextButton({ naming = true }, Modifier.testTag("out_site")) { Text(stringResource(R.string.mk_add_site)) }
    }
    if (picking) AppPicker(stringResource(R.string.mk_q_outside), apps, had, { picking = false }) { ticked ->
        picking = false
        sendChanges(had, ticked, Roads.OUTSIDE, act::moveApps)
    }
    if (naming) SiteDialog({ naming = false }) { act.moveSite(it, Roads.OUTSIDE) }
}
