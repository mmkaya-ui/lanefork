/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Layers
import com.celzero.bravedns.service.Layers.Lists
import com.celzero.bravedns.service.Layers.Past
import com.celzero.bravedns.service.Layers.Rule
import com.celzero.bravedns.service.Layers.Step
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.ui.compose.lines.lineColor
import com.celzero.bravedns.ui.compose.themeColor

/** [chips]: apps to pick from at once. [apps]: all of them. [sites]: names the app asked for lately. */
data class LayersState(
    val chips: List<RoadApp> = emptyList(),
    val apps: List<RoadApp> = emptyList(),
    val sites: List<String> = emptyList(),
    val way: Layers.Way? = null
)

interface LayersActions {
    fun pick(app: RoadApp)
    /** Null for any website; false when the text is no name of one. */
    fun ask(site: String?): Boolean
    /** Opens the screen where this step is set. */
    fun change(step: Step)
}

/** The way of one connection from the phone to the internet, see [Layers]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LayersContent(state: LayersState, act: LayersActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var broken by rememberSaveable { mutableStateOf(false) }
    val way = state.way
    PlainScreen(R.string.mk_layers_title) {
        Quiet(stringResource(R.string.mk_layers_about))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = if (way == null || state.chips.any { it.uid == way.app.uid }) state.chips else listOf(way.app) + state.chips
            chips.forEach { app ->
                FilterChip(way?.app?.uid == app.uid, { act.pick(app) }, { Text(app.name) }, Modifier.testTag("way_app_${app.uid}"), leadingIcon = { AppIcon(app, 20.dp) })
            }
            TextButton({ picking = true }, Modifier.testTag("way_other")) { Text(stringResource(R.string.mk_layers_other)) }
        }
        if (way != null) {
            val usual = way.road()?.takeIf { way.end() == Step.INTERNET && it.id != Roads.OUTSIDE }
            val without = usual?.id?.takeIf { broken }
            Text(headline(way, without), Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("way_head"),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Column(Modifier.testTag("way")) { Step.entries.forEach { Layer(it, way, without) { act.change(it) } } }
            if (usual != null) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(broken, role = Role.Switch) { broken = it }.testTag("way_broken"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(stringResource(R.string.mk_layers_what_if, usual.name), Modifier.weight(1f))
                    Switch(broken, null)
                }
            }
            Text(stringResource(R.string.mk_layers_sites, way.app.name), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(way.site == null, { act.ask(null) }, { Text(stringResource(R.string.mk_layers_any)) }, Modifier.testTag("way_any"))
                val sites = if (way.site == null || way.site in state.sites) state.sites else listOf(way.site) + state.sites
                sites.forEach { FilterChip(way.site == it, { act.ask(it) }, { Text(it) }, Modifier.testTag("way_site_$it")) }
                TextButton({ naming = true }, Modifier.testTag("way_name")) { Text(stringResource(R.string.mk_layers_name)) }
            }
        }
    }
    if (picking) OneApp(state.apps, { picking = false }) { picking = false; act.pick(it) }
    if (naming) SiteDialog({ naming = false }, act::ask)
}

@Composable
private fun headline(way: Layers.Way, broken: String?): String {
    val app = way.app.name
    val end = way.end(broken)
    return when {
        way.past == Past.OFF -> stringResource(R.string.mk_way_off, app)
        way.past == Past.PAUSED -> stringResource(R.string.mk_way_paused, app)
        way.past == Past.LEFT_ALONE -> stringResource(R.string.mk_way_alone, app)
        end == Step.RULES -> stringResource(if (way.rule == Rule.SETTING) R.string.mk_way_setting else R.string.mk_way_rule)
        end == Step.LISTS -> stringResource(R.string.mk_way_list)
        end == Step.VPN -> stringResource(R.string.mk_way_waits, app)
        else -> way.road(broken)?.takeIf { it.id != Roads.OUTSIDE }?.let { stringResource(R.string.mk_way_vpn, app, it.name) } ?: stringResource(R.string.mk_way_out, app)
    }
}

/** One step: a stop on the line that runs down, and what happens there. */
@Composable
private fun Layer(step: Step, way: Layers.Way, broken: String?, onChange: () -> Unit) {
    val end = way.end(broken)
    val road = way.road(broken)
    val last = step == end
    val skipped = way.past != null && step in Step.RULES..Step.VPN
    val beyond = step > end || skipped
    val stopped = last && end != Step.INTERNET
    val idle = themeColor(R.attr.primaryLightColorText).copy(alpha = 0.35f)
    val line = if (way.past != null || road == null || step < Step.VPN && end < Step.VPN) lineColor(Roads.OUTSIDE) else lineColor(road.id)
    val color by animateColorAsState(if (stopped) themeColor(R.attr.accentBad) else if (beyond) idle else line, label = "stop")
    val below by animateColorAsState(if (step == Step.INTERNET) Color.Transparent else if (step >= end) idle else line, label = "line")
    val (title, body) = words(step, way, broken)
    Row(
        Modifier.fillMaxWidth().drawBehind {
            val x = 14.dp.toPx()
            val y = 36.dp.toPx()
            val r = 9.dp.toPx()
            drawLine(below, Offset(x, y), Offset(x, size.height + y), 5.dp.toPx())
            // a square says "ends here", for eyes that do not see the red
            if (stopped) drawRoundRect(color, Offset(x - r, y - r), Size(2 * r, 2 * r), CornerRadius(3.dp.toPx()))
            else drawCircle(color, r, Offset(x, y))
        }.padding(start = 36.dp, bottom = 10.dp)
    ) {
        PlainCard(Modifier.testTag("layer_$step"), if (step == Step.APP) null else onChange) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(step.icon, color = if (beyond) themeColor(R.attr.primaryLightColorText) else if (stopped) themeColor(R.attr.accentBad) else line)
                Text(title, Modifier.weight(1f), color = themeColor(if (beyond) R.attr.primaryLightColorText else R.attr.primaryTextColor), style = MaterialTheme.typography.titleMedium)
                if (step != Step.APP) Chevron()
            }
            Quiet(body, Modifier.padding(top = 8.dp))
        }
    }
}

private val Step.icon: ImageVector get() = when (this) {
    Step.APP -> LaneIcons.Phone
    Step.RULES -> LaneIcons.Rules
    Step.LISTS -> LaneIcons.Shield
    Step.VPN -> LaneIcons.Lock
    Step.INTERNET -> LaneIcons.Globe
}

@Composable
private fun words(step: Step, way: Layers.Way, broken: String?): Pair<String, String> {
    val app = way.app.name
    val end = way.end(broken)
    val road = way.road(broken)
    val notAsked = stringResource(if (way.past != null) R.string.mk_layer_not_used else R.string.mk_layer_not_reached)
    val silent = step in Step.RULES..Step.VPN && (way.past != null || step > end)
    return when (step) {
        Step.APP -> stringResource(R.string.mk_layer_app, app) to
            (way.site?.let { stringResource(R.string.mk_layer_app_site, it) } ?: stringResource(R.string.mk_layer_app_any))
        Step.RULES -> stringResource(R.string.mk_layer_rules) to if (silent) notAsked else stringResource(when (way.rule) {
            Rule.NONE -> R.string.mk_layer_rules_none
            Rule.APP -> R.string.mk_layer_rules_app
            Rule.SITE -> R.string.mk_layer_rules_site
            Rule.SETTING -> R.string.mk_layer_rules_setting
            Rule.TRUSTED -> R.string.mk_layer_rules_trusted
        })
        Step.LISTS -> stringResource(R.string.mk_layer_lists) to when {
            silent -> notAsked
            way.lists == Lists.LISTED && way.listNames.isNotEmpty() -> stringResource(R.string.mk_layer_lists_on, way.listNames.split(",").joinToString(", ") { it.substringBefore(':') })
            else -> stringResource(when (way.lists) {
                Lists.OFF -> R.string.mk_layer_lists_off
                Lists.ASKED -> R.string.mk_layer_lists_asked
                Lists.CLEAR -> R.string.mk_layer_lists_clear
                Lists.LISTED -> R.string.mk_layer_lists_listed
                Lists.SKIPPED -> R.string.mk_layer_lists_skipped
            })
        }
        Step.VPN -> {
            val vpn = road?.takeIf { it.id != Roads.OUTSIDE }
            val down = way.roads.firstOrNull { it.id != Roads.OUTSIDE && (it.id == broken || it.state == Road.State.DOWN) }?.name
            when {
                silent -> stringResource(R.string.mk_layer_vpn) to notAsked
                vpn != null -> stringResource(R.string.mk_layer_vpn_carries, vpn.name) to when {
                    down != null && way.roads.first().id != vpn.id -> stringResource(R.string.mk_layer_vpn_took_over, down)
                    else -> stringResource(R.string.mk_layer_vpn_sealed) + " " + ifItStops(way, vpn, app)
                }
                road != null && down != null -> stringResource(R.string.mk_layer_vpn_none) to stringResource(R.string.mk_layer_vpn_down_out, down)
                road != null -> stringResource(R.string.mk_layer_vpn_none) to stringResource(R.string.mk_layer_vpn_out)
                down != null -> stringResource(R.string.mk_layer_vpn_down, down) to stringResource(R.string.mk_layer_vpn_waits, app)
                else -> stringResource(R.string.mk_layer_vpn_missing) to stringResource(R.string.mk_layer_vpn_missing_waits, app)
            }
        }
        Step.INTERNET -> stringResource(R.string.mk_layer_internet) to when {
            step > end -> stringResource(R.string.mk_layer_internet_nothing)
            road != null && road.id != Roads.OUTSIDE && way.past == null -> stringResource(R.string.mk_layer_internet_vpn, road.name)
            else -> stringResource(R.string.mk_layer_internet_own)
        }
    }
}

@Composable
private fun ifItStops(way: Layers.Way, vpn: Road, app: String): String {
    val next = way.road(vpn.id)
    return when {
        next == null -> stringResource(R.string.mk_layer_vpn_if_waits, vpn.name, app)
        next.id == Roads.OUTSIDE -> stringResource(R.string.mk_layer_vpn_if_out, vpn.name, app)
        else -> stringResource(R.string.mk_layer_vpn_if_next, vpn.name, next.name)
    }
}

/** Picks one app from a list that can be searched. */
@Composable
internal fun OneApp(apps: List<RoadApp>, onDismiss: () -> Unit, onPick: (RoadApp) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mk_layers_other)) },
        text = {
            Column {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().testTag("one_search"), singleLine = true, label = { Text(stringResource(R.string.mk_search_apps)) })
                LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 8.dp)) {
                    items(apps.filter { it.name.contains(search.trim(), ignoreCase = true) }, key = { it.uid }) { app ->
                        TextButton({ onPick(app) }, Modifier.fillMaxWidth().testTag("one_${app.uid}")) {
                            AppIcon(app)
                            Text(app.name, Modifier.weight(1f).padding(start = 12.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.lbl_cancel)) } }
    )
}
