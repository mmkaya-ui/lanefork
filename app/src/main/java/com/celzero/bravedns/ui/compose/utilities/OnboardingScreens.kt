// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.utilities

import com.celzero.bravedns.ui.compose.simple.onItsSide
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.celzero.bravedns.ui.compose.lines.lineColor
import com.celzero.bravedns.ui.compose.simple.Group
import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.MainButton
import com.celzero.bravedns.ui.compose.simple.Moves
import com.celzero.bravedns.ui.compose.simple.PlainCard
import com.celzero.bravedns.ui.compose.controls.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.celzero.bravedns.ui.activity.WelcomeActivity
import com.celzero.bravedns.ui.activity.WelcomeActivity.Companion.SLIDE_COUNT
import com.celzero.bravedns.ui.custom.WelcomeIllustrationView
import com.celzero.bravedns.util.Utilities
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.themeColor
import kotlinx.coroutines.flow.distinctUntilChanged

/** ViewPager's currentItem changes synchronously, before its scroll animation settles. */
class WelcomePermission(val title: Int, val description: Int, val granted: Boolean,
    val optional: Boolean = false, val request: () -> Unit)

class WelcomeUiState(initial: Int = 0) {
    var currentItem by mutableIntStateOf(initial.coerceIn(0, SLIDE_COUNT - 1))
    var requestVersion by mutableIntStateOf(0)
    var pending by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var permissions by mutableStateOf(emptyList<WelcomePermission>())
    fun goTo(page: Int) {
        currentItem = page
        pending = true
        requestVersion++
    }
}

@Composable
fun WelcomeScreen(state: WelcomeUiState, skip: () -> Unit, start: () -> Unit) {
    val navigation = WelcomeActivity.resolveNavigationState(state.currentItem, SLIDE_COUNT, state.ready)
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = state.currentItem) { SLIDE_COUNT }
    LaunchedEffect(state.requestVersion) {
        if (!state.pending) return@LaunchedEffect
        val request = state.requestVersion
        try { pager.animateScrollToPage(state.currentItem) }
        finally { if (request == state.requestVersion) { state.currentItem = pager.currentPage; state.pending = false } }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.distinctUntilChanged().collect { if (!state.pending) state.currentItem = it }
    }
    val low = onItsSide()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp), Alignment.CenterEnd) {
            if (navigation.skipVisibility == android.view.View.VISIBLE) TextButton(skip, Modifier.testTag("welcome.skip")) {
                Text(stringResource(R.string.skip), style = MaterialTheme.typography.titleMedium)
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).testTag("welcome.pager")) { page ->
            if (low) Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f), Alignment.Center) { WelcomePicture(page, state.ready) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { WelcomeWords(page, state) }
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WelcomePicture(page, state.ready)
                WelcomeWords(page, state)
            }
        }
        val next: @Composable (Modifier) -> Unit = { room ->
            MainButton(stringResource(navigation.nextTextRes), modifier = room.padding(horizontal = 24.dp, vertical = 16.dp).testTag("welcome.next")) {
                if (state.currentItem == SLIDE_COUNT - 1) start() else state.goTo(state.currentItem + 1)
            }
        }
        if (low) Row(verticalAlignment = Alignment.CenterVertically) { Dots(state, Modifier.weight(1f)); next(Modifier.weight(1f)) }
        else { Dots(state, Modifier.fillMaxWidth().padding(top = 16.dp)); next(Modifier) }
    }
}

@Composable
private fun Dots(state: WelcomeUiState, modifier: Modifier) {
    Row(modifier, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        repeat(SLIDE_COUNT) { index ->
            val here = state.currentItem == index
            val width by animateDpAsState(if (here) 24.dp else 8.dp, Moves.quick(), label = "page")
            Box(Modifier.size(width.coerceAtLeast(0.dp), 8.dp).background(if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .semantics { selected = here; contentDescription = "${index + 1} / $SLIDE_COUNT" })
        }
    }
}

@Composable
private fun WelcomePicture(page: Int, ready: Boolean) {
    if (page == 0) ThreeRoads(Modifier.padding(vertical = 24.dp))
    else AndroidView(factory = { WelcomeIllustrationView(it) },
        modifier = Modifier.fillMaxWidth().height(if (page == SLIDE_COUNT - 1) 110.dp else 220.dp),
        update = {
            it.mode = WelcomeIllustrationView.Mode.entries[page]
            it.isReadyState = ready
        })
}

@Composable
private fun WelcomeWords(page: Int, state: WelcomeUiState) {
    val titles = listOf(R.string.mk_welcome_vpns, R.string.welcome_dns_title, R.string.mk_welcome_apps, R.string.mk_welcome_add, R.string.hsf_start_dialog_header)
    val texts = listOf(R.string.mk_welcome_vpns_text, R.string.welcome_dns_text, R.string.mk_welcome_apps_text, R.string.mk_welcome_add_text, R.string.mk_welcome_start_text)
    val title = if (page == SLIDE_COUNT - 1) {
        val name = if (Utilities.isAlphaBuild()) R.string.app_name_alpha else R.string.app_name
        stringResource(titles[page], stringResource(name))
    } else stringResource(titles[page])
    Text(title, Modifier.padding(top = 16.dp).semantics { heading() }, color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
    Text(stringResource(texts[page]), Modifier.padding(top = 12.dp, bottom = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    if (page == SLIDE_COUNT - 1) Group {
        state.permissions.forEach { permission ->
            PlainCard(onClick = if (permission.granted) null else permission.request) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(stringResource(permission.title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(permission.description), Modifier.padding(top = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        if (WelcomeActivity.shouldShowOptionalSection(permission.optional)) Text(stringResource(R.string.lbl_optional), Modifier.padding(top = 2.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(if (permission.granted) R.string.lbl_allowed else R.string.allow), style = MaterialTheme.typography.titleSmall,
                        color = if (permission.granted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** What the app is for, in one picture: three apps leave one phone on three roads. They are drawn once. */
@Composable
private fun ThreeRoads(modifier: Modifier = Modifier) {
    val apps = listOf(R.string.mk_welcome_bank to R.string.mk_welcome_bank_way, R.string.mk_welcome_browser to R.string.mk_welcome_browser_way,
        R.string.mk_welcome_mail to R.string.mk_welcome_mail_way)
    val colors = listOf(MaterialTheme.colorScheme.outline, lineColor("1"), lineColor("2"))
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val phone = rememberVectorPainter(LaneIcons.Phone)
    val ink = MaterialTheme.colorScheme.onPrimary
    val ground = MaterialTheme.colorScheme.primary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).clearAndSetSemantics { }) {
        Canvas(Modifier.weight(0.9f).fillMaxHeight()) {
            scale(if (rtl) -1f else 1f, 1f) {
                val from = Offset(32.dp.toPx(), size.height / 2)
                colors.forEachIndexed { i, color ->
                    val to = Offset(size.width - 12.dp.toPx(), size.height * (i + 0.5f) / colors.size)
                    val middle = (from.x + to.x) / 2
                    val road = Path().apply { moveTo(from.x, from.y); cubicTo(middle, from.y, middle, to.y, to.x, to.y) }
                    val measure = PathMeasure().apply { setPath(road, false) }
                    val shown = Path().also { measure.getSegment(0f, measure.length * drawn.value, it, true) }
                    drawPath(shown, color, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    if (drawn.value > 0.98f) drawCircle(color, 8.dp.toPx(), to)
                }
                drawCircle(ground, 28.dp.toPx(), from)
                translate(from.x - 14.dp.toPx(), from.y - 14.dp.toPx()) { with(phone) { draw(Size(28.dp.toPx(), 28.dp.toPx()), colorFilter = ColorFilter.tint(ink)) } }
            }
        }
        Column(Modifier.weight(1f)) {
            apps.forEach { (app, way) ->
                Column(Modifier.fillMaxWidth().heightIn(min = 72.dp).weight(1f).padding(start = 8.dp), Arrangement.Center) {
                    Text(stringResource(app), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(way), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable fun AppLockScreen() {
    Surface(Modifier.fillMaxSize(), color = themeColor(R.attr.background)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            utilityImage(R.drawable.ic_launcher, Modifier.size(108.dp), stringResource(R.string.app_name))
        }
    }
}

/** Alerts' baseline controller and adapter are disabled; retain the empty visible surface. */
@Composable fun AlertsScreen() { Surface(Modifier.fillMaxSize(), color = themeColor(R.attr.background)) {} }
