// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.utilities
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

@Composable fun PauseScreen(ui: PauseUiState) {
    Surface(Modifier.fillMaxSize(), color = themeColor(R.attr.background)) {
        if (onItsSide()) Row(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Clock(ui) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Steps(ui) }
        } else Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Clock(ui)
            Steps(ui)
        }
    }
}

@Composable private fun Clock(ui: PauseUiState) {
    Text(ui.pacTimerText.text.toString().replaceFirstChar(Char::titlecase), Modifier.semantics { heading() },
        color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium)
    Text(ui.pacTimer.text.toString(), Modifier.padding(top = 8.dp).testTag(ui.pacTimer.tag).semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.primary, maxLines = 1,
        style = MaterialTheme.typography.displayLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 72.sp, lineHeight = 80.sp, fontFeatureSettings = "tnum"))
}

@Composable private fun Steps(ui: PauseUiState) {
    Row(Modifier.padding(vertical = 24.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
        PauseRepeatControl(ui.pacMinusIv, stringResource(R.string.mk_pause_less), LaneIcons.Minus)
        PauseRepeatControl(ui.pacPlusIv, stringResource(R.string.mk_pause_more), LaneIcons.Plus)
    }
    Text(ui.pacTimerDesc.text.toString(), Modifier.padding(bottom = 32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    MainButton(stringResource(R.string.notif_dialog_pause_dialog_positive), LaneIcons.Play, Modifier.testTag(ui.pacStopIv.tag)) { ui.pacStopIv.performClick() }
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
