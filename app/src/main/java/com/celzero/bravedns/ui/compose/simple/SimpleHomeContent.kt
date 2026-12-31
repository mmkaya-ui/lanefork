/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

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
import com.celzero.bravedns.ui.compose.lines.RouteMapCard
import com.celzero.bravedns.ui.compose.lines.lineColor
import com.celzero.bravedns.ui.compose.themeColor

interface SimpleActions {
    /** Its connections in the last 24 hours, null when unknown. */
    suspend fun past(what: Moving): Preview.Effect?
    fun pause()
    /** Shows what happens to a connection, step by step. */
    fun openLayers()
    /** Sends what was not given a road over [road]. */
    fun moveRest(road: String)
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
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = themeColor(R.attr.primaryTextColor)) {
        WithBar({ HomeBar(act, it) }) { room ->
            Column(
                room.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(R.string.app_name), Modifier.padding(bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                Status(state, running, act)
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
                Group(title = stringResource(R.string.mk_group_ways)) {
                    if (state.map.vpns.isNotEmpty()) RouteMapCard(state.map, onOpen = act::openMap)
                    PlainCard(Modifier.testTag("layers"), act::openLayers) {
                        RowParts(LaneIcons.Layers, { Chevron() }) {
                            Text(stringResource(R.string.mk_layers_title), style = MaterialTheme.typography.titleMedium)
                            Quiet(stringResource(R.string.mk_layers_short))
                        }
                    }
                }
                Group(title = stringResource(R.string.mk_group_choices)) {
                Choice("blocking", LaneIcons.Shield, R.string.mk_q_block, blockingName(state.blocking), open, ::toggle) {
                    Blocking.entries.forEach { level ->
                        Answer("block_$level", state.blocking == level, blockingName(level), stringResource(blockingAbout(level))) { act.setBlocking(level) }
                    }
                    Quiet(stringResource(R.string.mk_block_source), Modifier.padding(top = 8.dp))
                }
                Choice("vpn", LaneIcons.Lock, R.string.mk_q_vpn, vpnSummary(state), open, ::toggle) { VpnChoice(state, apps, act) }
                Choice("outside", LaneIcons.Outside, R.string.mk_q_outside, outsideSummary(state), open, ::toggle) { OutsideChoice(state, apps, suggestions, act) }
                if (router != null || state.routerFilter) {
                    Choice("router", LaneIcons.Router, R.string.mk_q_router, stringResource(if (state.routerFilter) R.string.mk_yes else R.string.mk_no), open, ::toggle) {
                        Answer("router_yes", state.routerFilter, stringResource(R.string.mk_yes), if (router != null) stringResource(R.string.mk_router_yes, router) else stringResource(R.string.mk_router_yes_plain)) { act.setRouterFilter(true) }
                        Answer("router_no", !state.routerFilter, stringResource(R.string.mk_no), stringResource(R.string.mk_router_no)) { act.setRouterFilter(false) }
                    }
                }
                if (state.map.vpns.isNotEmpty()) {
                    Choice("drop", LaneIcons.Broken, R.string.mk_q_drop, stringResource(if (state.stopOnDrop) R.string.mk_drop_stop else R.string.mk_drop_go), open, ::toggle) {
                        Answer("drop_stop", state.stopOnDrop, stringResource(R.string.mk_drop_stop), stringResource(R.string.mk_drop_stop_about)) { act.setStopOnDrop(true) }
                        Answer("drop_go", !state.stopOnDrop, stringResource(R.string.mk_drop_go), stringResource(R.string.mk_drop_go_about)) { act.setStopOnDrop(false) }
                    }
                }
                }
            }
        }
    }
}

/** The page with its bar below, or beside it on a phone on its side. */
@Composable
private fun WithBar(bar: @Composable (beside: Boolean) -> Unit, page: @Composable (Modifier) -> Unit) {
    if (onItsSide()) Row(Modifier.fillMaxSize()) { page(Modifier.weight(1f).fillMaxHeight()); bar(true) }
    else Column(Modifier.fillMaxSize()) { page(Modifier.weight(1f)); bar(false) }
}

@Composable
private fun Status(state: SimpleMode.State, running: Boolean, act: SimpleActions) {
    val resources = LocalResources.current
    val status = statusOf(resources, state, running, roads = false)
    var moving by remember { mutableStateOf<Moving?>(null) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(themeColor(androidx.cardview.R.attr.cardBackgroundColor)).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val road = state.road?.takeIf { state.vpnFor != VpnFor.NOTHING }
            Badge(running, status.alarm, if (status.alarm) colors.errorContainer else if (running) colors.primaryContainer else colors.surfaceVariant) {
                Points(running && road != null, if (running) road?.let { lineColor(it.id) } ?: colors.primary else themeColor(R.attr.primaryLightColorText), Modifier.size(36.dp))
            }
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.testTag("status")) {
                Text(status.head, style = MaterialTheme.typography.headlineSmall, color = if (status.alarm) themeColor(R.attr.accentBad) else themeColor(R.attr.primaryTextColor))
                if (status.body.isNotEmpty()) Quiet(status.body, Modifier.padding(top = 4.dp))
            }
        }
        if (running) HomeSentence(state.map, { moving = it }, act::openMap, Modifier.padding(top = 16.dp))
        Spacer(Modifier.height(20.dp))
        if (running) {
            // most who press "stop" want it off for a moment only, and then forget to start it again
            MainButton(stringResource(R.string.mk_pause_15), LaneIcons.Pause, Modifier.testTag("pause"), onClick = act::pause)
            TextButton(act::startOrStop, Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).testTag("start_stop")) { Text(stringResource(R.string.mk_stop)) }
        } else {
            MainButton(stringResource(R.string.mk_start), LaneIcons.Play, Modifier.testTag("start_stop"), onClick = act::startOrStop)
        }
    }
    moving?.let { m -> MoveDialog(m, state.map, act::past, { moving = null }) { to -> moving = null; move(m, to, act) } }
}

/** Where one goes from here, within reach of the thumb. */
@Composable
private fun HomeBar(act: SimpleActions, beside: Boolean) {
    if (beside) {
        Column(Modifier.width(104.dp).fillMaxHeight().padding(end = 8.dp, top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            BarPart("why", LaneIcons.Help, R.string.mk_why_button, MaterialTheme.colorScheme.secondaryContainer, Modifier.weight(1.4f).fillMaxWidth(), act::openWhy)
            BarPart("to_more", LaneIcons.Search, R.string.mk_more, MaterialTheme.colorScheme.surfaceContainerHigh, Modifier.weight(1f).fillMaxWidth(), act::openMore)
            BarPart("to_advanced", LaneIcons.Tune, R.string.mk_advanced, MaterialTheme.colorScheme.surfaceContainerHigh, Modifier.weight(1f).fillMaxWidth(), act::openAdvanced)
        }
        return
    }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 3.dp) {
        Row(Modifier.padding(4.dp).height(IntrinsicSize.Min)) {
            BarPart("why", LaneIcons.Help, R.string.mk_why_button, MaterialTheme.colorScheme.secondaryContainer, Modifier.weight(1.6f).fillMaxHeight(), act::openWhy)
            BarPart("to_more", LaneIcons.Search, R.string.mk_more, Color.Transparent, Modifier.weight(1f).fillMaxHeight(), act::openMore)
            BarPart("to_advanced", LaneIcons.Tune, R.string.mk_advanced, Color.Transparent, Modifier.weight(1f).fillMaxHeight(), act::openAdvanced)
        }
    }
}

@Composable
private fun BarPart(tag: String, icon: ImageVector, label: Int, ground: Color, room: Modifier, onClick: () -> Unit) {
    Column(
        room.clip(RoundedCornerShape(24.dp)).background(ground).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 8.dp).testTag(tag),
        Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally
    ) {
        Icon(icon, null, Modifier.size(22.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

private fun move(what: Moving, to: String?, act: SimpleActions) {
    if (to == what.from) return
    when (what) {
        is Moving.App -> act.moveApps(setOf(what.app.uid), to)
        is Moving.Site -> act.moveSite(what.name, to)
        is Moving.Rest -> if (to != null) act.moveRest(to)
    }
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
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.mk_extras, n, n), style = MaterialTheme.typography.titleMedium)
            Quiet(stringResource(R.string.mk_extras_about))
        }
    }
}

@Composable
private fun Choice(id: String, icon: ImageVector, title: Int, now: String, open: String, onToggle: (String) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val isOpen = open == id
    val said = stringResource(if (isOpen) R.string.mk_is_open else R.string.mk_is_closed)
    PlainCard {
        RowParts(icon, { Chevron(isOpen) }, Modifier.clickable(role = Role.Button) { onToggle(id) }.semantics { stateDescription = said }.testTag("choice_$id")) {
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
        else -> androidx.compose.ui.res.pluralStringResource(R.plurals.mk_vpn_now_chosen, state.road?.apps?.size ?: 0, state.road?.apps?.size ?: 0, name)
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
