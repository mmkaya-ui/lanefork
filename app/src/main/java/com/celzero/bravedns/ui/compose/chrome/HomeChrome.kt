// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.chrome

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.SoftDialogWindow
import com.celzero.bravedns.ui.compose.controls.*
import com.celzero.bravedns.ui.compose.help.HelpOnHold
import com.celzero.bravedns.ui.compose.help.helpTexts
import com.celzero.bravedns.ui.compose.home.HomeTourAnchors
import com.celzero.bravedns.ui.compose.home.homeTourAnchor
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.Moves
import com.celzero.bravedns.ui.compose.simple.Paint
import com.celzero.bravedns.ui.compose.simple.isDark
import com.celzero.bravedns.ui.compose.simple.mainGround
import com.celzero.bravedns.ui.compose.simple.onMainGround

internal data class RootNavigationItem(val id: Int, val icon: ImageVector, val label: Int)

internal val rootNavigationItems = listOf(
    RootNavigationItem(R.id.homeScreenFragment, LaneIcons.Home, R.string.txt_home),
    RootNavigationItem(R.id.vpnServers, LaneIcons.Lines, R.string.nav_vpns),
    RootNavigationItem(R.id.summaryStatisticsFragment, LaneIcons.Pulse, R.string.nav_activity),
    RootNavigationItem(R.id.configureFragment, LaneIcons.Tune, R.string.nav_settings),
)

/** "About" is a page of the settings. */
private fun tabOf(destination: Int): Int = if (destination == R.id.aboutFragment) R.id.configureFragment else destination

private val BAR_HEIGHT = 68.dp
private val BAR_GAP = 12.dp

/** The room that the floating bar takes from the page below it, without the strip of Android's own buttons. */
internal val BAR_ROOM = BAR_HEIGHT + BAR_GAP * 2

/** The four places of the app. The bar floats over the page; only the place one is at has its name on it. */
@Composable
fun HomeBottomNavigation(
    selectedItem: Int,
    anchors: HomeTourAnchors,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    onSelect: (Int) -> Unit,
) {
    val dark = isDark()
    val shape = RoundedCornerShape(BAR_HEIGHT / 2)
    Box(modifier.fillMaxWidth().windowInsetsPadding(windowInsets).padding(bottom = BAR_GAP, start = 8.dp, end = 8.dp), Alignment.Center) {
        Row(
            Modifier.testTag("root_navigation").homeTourAnchor(R.id.nav_view, anchors)
                .shadow(14.dp, shape).background(barColor(), shape)
                // in the dark a shadow does not show, so a thin line tells the bar from the page
                .then(if (dark) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape) else Modifier)
                // what is between the parts belongs to the bar, not to the page under it
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(6.dp).selectableGroup(),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically
        ) {
            rootNavigationItems.forEach { item -> Tab(item, tabOf(selectedItem) == item.id, anchors) { onSelect(item.id) } }
        }
    }
}

@Composable
private fun barColor(): Color = MaterialTheme.colorScheme.surfaceContainerHigh.compositeOver(MaterialTheme.colorScheme.background).copy(alpha = 0.96f)

@Composable
private fun chosenGround(): Color = if (isDark()) mainGround() else Paint.Navy

@Composable
private fun onChosenGround(): Color = if (isDark()) onMainGround() else Color.White

@Composable
private fun Tab(item: RootNavigationItem, chosen: Boolean, anchors: HomeTourAnchors, onClick: () -> Unit) {
    val name = stringResource(item.label)
    val ground by animateColorAsState(if (chosen) chosenGround() else Color.Transparent, Moves.color(), label = "tab")
    val ink = if (chosen) onChosenGround() else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.homeTourAnchor(item.id, anchors).height(BAR_HEIGHT - 12.dp).widthIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(ground)
            .selectable(chosen, role = Role.Tab, onClick = onClick).testTag("root_nav_${item.id}")
            .then(if (chosen) Modifier else Modifier.semantics { contentDescription = name })
            .animateContentSize(Moves.quick()).padding(horizontal = if (chosen) 18.dp else 16.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically
    ) {
        HelpOnHold(helpTexts[item.label]?.let { stringResource(it) }) { Icon(item.icon, null, Modifier.size(24.dp), tint = ink) }
        if (chosen) Text(name, color = ink, maxLines = 1, softWrap = false, style = tabStyle())
    }
}

/** The names of the places do not grow with the letters of the phone without end: the bar has to fit on it. */
@Composable
private fun tabStyle(): TextStyle {
    val scale = LocalDensity.current.fontScale
    return MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = (15f * minOf(scale, 1.2f) / scale).sp, lineHeight = 1.2.em)
}

/** The same places at the side, for a phone on its side: a bar below would take a quarter of the height. */
@Composable
internal fun HomeSideNavigation(selectedItem: Int, anchors: HomeTourAnchors, windowInsets: WindowInsets, onSelect: (Int) -> Unit) {
    NavigationRail(Modifier.testTag("root_navigation").homeTourAnchor(R.id.nav_view, anchors), containerColor = barColor().copy(alpha = 1f), windowInsets = windowInsets) {
        rootNavigationItems.forEach { item ->
            val chosen = tabOf(selectedItem) == item.id
            NavigationRailItem(
                selected = chosen,
                onClick = { onSelect(item.id) },
                icon = { HelpOnHold(helpTexts[item.label]?.let { stringResource(it) }) { Icon(item.icon, null, Modifier.size(24.dp)) } },
                label = { Text(stringResource(item.label), maxLines = 1, style = tabStyle().copy(fontSize = tabStyle().fontSize * 0.8f)) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = onChosenGround(),
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = chosenGround(),
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.weight(1f).testTag("root_nav_${item.id}").homeTourAnchor(item.id, anchors),
            )
        }
    }
}

/** Local window state: the original AlertDialogs were not persisted through recreation. */
class HomeChromeDialog(
    val title: String,
    val message: String,
    val positiveLabel: String,
    val negativeLabel: String? = null,
    val dismissible: Boolean = true,
    private val onPositive: () -> Unit = {},
    private val onNegative: () -> Unit = {},
) {
    private var closed = false
    fun positive(onDismiss: () -> Unit) = finish(onPositive, onDismiss)
    fun negative(onDismiss: () -> Unit) = finish(onNegative, onDismiss)
    fun dismiss(onDismiss: () -> Unit) { if (dismissible) finish({}, onDismiss) }
    private fun finish(action: () -> Unit, onDismiss: () -> Unit) {
        if (closed) return
        closed = true
        action() // Preserve the original button listener before dismissal.
        onDismiss()
    }
}

@Composable
fun HomeChromeDialogContent(dialog: HomeChromeDialog, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { dialog.dismiss(onDismiss) },
        title = { Text(dialog.title) },
        text = { SoftDialogWindow(); Text(dialog.message) },
        confirmButton = {
            OriginalButton("@dialog_positive", onClick = { dialog.positive(onDismiss) }, modifier = Modifier.testTag("root_dialog_positive")) {
                Text(dialog.positiveLabel)
            }
        },
        dismissButton = if (dialog.negativeLabel == null) null else ({
            OriginalButton("@dialog_negative", onClick = { dialog.negative(onDismiss) }, modifier = Modifier.testTag("root_dialog_negative")) {
                Text(dialog.negativeLabel)
            }
        }),
        properties = DialogProperties(dismissOnBackPress = dialog.dismissible, dismissOnClickOutside = dialog.dismissible),
    )
}
