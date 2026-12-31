// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.utilities
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.em
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.ui.compose.lines.LaneHero
import com.celzero.bravedns.ui.compose.lines.darkClock
import com.celzero.bravedns.ui.compose.lines.Station
import com.celzero.bravedns.ui.compose.lines.stationsOf
import com.celzero.bravedns.ui.compose.simple.ButtonPart
import com.celzero.bravedns.ui.compose.simple.ConnectedButtons
import com.celzero.bravedns.ui.compose.simple.Paint
import com.celzero.bravedns.ui.compose.simple.onItsSide
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.MainButton
import android.view.MotionEvent
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.themeColor
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.onFocusChanged

/** [map]: the lines that wait for the end of the pause. */
@Composable internal fun PauseScreen(ui: PauseUiState, map: RoadMap = RoadMap()) {
    val stations = stationsOf(map, false, stringResource(R.string.hero_paused))
    Surface(Modifier.fillMaxSize(), color = themeColor(R.attr.background)) {
        if (LocalConfiguration.current.screenWidthDp >= 600) Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) { Clock(ui, stations, true) }
            Column(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)).verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center) { Steps(ui) }
        } else Column(Modifier.fillMaxSize().darkClock().verticalScroll(rememberScrollState())) {
            Clock(ui, stations, false)
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp)) { Steps(ui) }
        }
    }
}

@Composable private fun Clock(ui: PauseUiState, stations: List<Station>, beside: Boolean) {
    LaneHero(stringResource(R.string.hero_paused), "", stations, if (beside) Modifier.fillMaxHeight() else Modifier, Paint.Amber, beside) {
        Text(ui.pacTimer.text.toString(), Modifier.padding(top = 4.dp).testTag(ui.pacTimer.tag), color = Color.White, maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.displayMedium.copy(fontSize = 40.sp, lineHeight = 1.15.em, fontFeatureSettings = "tnum"))
        Text(ui.pacTimerDesc.text.toString(), Modifier.padding(top = 6.dp), color = Paint.OnNavy, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable private fun Steps(ui: PauseUiState) {
    ConnectedButtons(ButtonPart(stringResource(R.string.notif_dialog_pause_dialog_positive), LaneIcons.Play, ui.pacStopIv.tag) { ui.pacStopIv.performClick() }, ground = Paint.Amber, onGround = Paint.Navy)
    Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        PauseRepeatControl(ui.pacMinusIv, stringResource(R.string.mk_pause_less), LaneIcons.Minus)
        PauseRepeatControl(ui.pacPlusIv, stringResource(R.string.mk_pause_more), LaneIcons.Plus)
    }
}

/** Baseline long-click returns false: a completed long hold also dispatches the release click. */
@Composable private fun PauseRepeatControl(control: UtilityControl, label: String, icon: ImageVector) {
    DisposableEffect(control) { onDispose { control.dispatchTouch(MotionEvent.ACTION_CANCEL) } }
    var hadFocus by remember { mutableStateOf(false) }
    Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).testTag(control.tag).semantics {
        role = Role.Button; contentDescription = label
        onClick { control.performClick(); true }
        onLongClick { control.performLongClick(); control.dispatchTouch(MotionEvent.ACTION_UP); control.performClick(); true }
    }.onKeyEvent { event ->
        if (event.key != Key.Enter && event.key != Key.Spacebar && event.key != Key.DirectionCenter) false
        else { if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 1) control.performLongClick(); if (event.type == KeyEventType.KeyUp) { control.dispatchTouch(MotionEvent.ACTION_UP); control.performClick() }; true }
    }.onFocusChanged { state ->
        if (hadFocus && !state.isFocused) control.dispatchTouch(MotionEvent.ACTION_CANCEL)
        hadFocus = state.isFocused
    }.focusable().pointerInput(control) {
        detectTapGestures(onLongPress = { control.performLongClick() }, onPress = {
            val released = tryAwaitRelease()
            control.dispatchTouch(if (released) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL)
            if (released) control.performClick()
        })
    }, contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
}
