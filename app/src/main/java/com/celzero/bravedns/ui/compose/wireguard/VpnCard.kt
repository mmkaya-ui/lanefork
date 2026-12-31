/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.wireguard

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.chrome.homeNavigationClearance
import com.celzero.bravedns.ui.compose.lines.Lines
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.Moves
import com.celzero.bravedns.ui.compose.simple.Paint
import com.celzero.bravedns.ui.compose.themeColor

/** Around the cards of the VPNs, with room for the bar that floats over the last one. */
@Composable
internal fun vpnListPadding() = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = homeNavigationClearance(24.dp, 16.dp))

/** A VPN as one large card in the colour of its line: grey while it is off, red when it does not work. */
@Composable
internal fun VpnCard(line: String?, card: WgControlState, flag: WgControlState, name: WgControlState, id: WgControlState, status: WgControlState, switch: WgControlState, facts: List<WgControlState>) {
    val on = switch.isChecked
    val failing = on && card.strokeWidth > 0 && Color(card.strokeColor) == themeColor(R.attr.chipTextNegative)
    val ground by animateColorAsState(if (failing) Paint.Red else if (on) Lines.fillOf(line.orEmpty()) else Paint.GreyTile, Moves.color(), label = "card")
    Column(
        Modifier.fillMaxWidth().heightIn(min = 132.dp).clip(RoundedCornerShape(32.dp)).background(ground)
            .clickable(role = Role.Button) { card.performClick() }.padding(start = 22.dp, end = 18.dp, top = 18.dp, bottom = 18.dp),
        Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 2.dp, end = 12.dp)) {
                Text(listOf(if (flag.isVisible) flag.text.toString() else "", name.text.toString()).filter { it.isNotBlank() }.joinToString(" "),
                    color = Paint.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 25.sp, lineHeight = 29.sp))
                // the number is the one the logs use
                val state = listOf(if (status.isVisible) status.text.toString() else "", id.text.toString()).filter { it.isNotBlank() }.joinToString(" ")
                if (state.isNotEmpty()) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (failing) Icon(LaneIcons.Broken, null, Modifier.size(18.dp), tint = Paint.Navy)
                    Text(state, color = Paint.Navy, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Switch(on, { switch.performClick() }, Modifier.semantics { contentDescription = name.text.toString() }, colors = SwitchDefaults.colors(
                checkedThumbColor = ground, checkedTrackColor = Paint.Navy, checkedBorderColor = Paint.Navy,
                uncheckedThumbColor = Paint.Navy, uncheckedTrackColor = Color.Transparent, uncheckedBorderColor = Paint.Navy))
        }
        val said = facts.filter { it.isVisible && it.text.isNotBlank() }
        if (said.isNotEmpty()) FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
            said.forEach { FactChip(it.text.toString().trim()) }
        }
    }
}

@Composable
private fun FactChip(text: String) {
    Text(text, Modifier.clip(RoundedCornerShape(14.dp)).background(Paint.Navy.copy(alpha = 0.12f)).padding(horizontal = 11.dp, vertical = 6.dp), color = Paint.Navy, style = MaterialTheme.typography.labelLarge)
}
