// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.chrome

import com.celzero.bravedns.ui.compose.simple.onItsSide
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.home.HomeTourAnchors
import com.celzero.bravedns.ui.compose.themeColor

/** The room at the end of a page that the floating bar lies over; null where there is no such bar. */
internal val LocalBarRoom = staticCompositionLocalOf<Dp?> { null }

/** What a page keeps free at its end: the bar and a gap below the home shell, [legacyPadding] anywhere else. */
@Composable
internal fun homeNavigationClearance(legacyPadding: Dp, contentGap: Dp = 0.dp): Dp =
    LocalBarRoom.current?.let { it + contentGap } ?: legacyPadding

/** The page fills the screen and runs on under the bar that floats over its end. */
@Composable
internal fun HomeChromeLayout(
    selectedItem: Int,
    anchors: HomeTourAnchors,
    onSelect: (Int) -> Unit,
    bottomInsets: WindowInsets,
    modifier: Modifier = Modifier,
    showNavigation: Boolean = true,
    content: @Composable () -> Unit,
) {
    val beside = showNavigation && onItsSide()
    val below = showNavigation && !beside
    val strip = bottomInsets.asPaddingValues().calculateBottomPadding()
    // One structure for all cases: a page that got another place in it would lose its Fragment, and stay empty.
    Row(modifier.fillMaxSize().background(themeColor(R.attr.background))) {
        if (beside) HomeSideNavigation(selectedItem, anchors, WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start), onSelect)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.fillMaxSize().clipToBounds().testTag("root_content_viewport")
                .windowInsetsPadding(WindowInsets.safeDrawing.only(if (beside) WindowInsetsSides.End else WindowInsetsSides.Horizontal))
                .consumeWindowInsets(bottomInsets)) {
                CompositionLocalProvider(LocalBarRoom provides strip + if (below) BAR_ROOM else 0.dp) { content() }
            }
            if (below) HomeBottomNavigation(selectedItem, anchors, Modifier.align(Alignment.BottomCenter), bottomInsets, onSelect)
        }
    }
}

/** For pages that are both: a place of the home shell, or a screen of their own. */
@Composable
internal fun Modifier.pageInsets(): Modifier = if (LocalBarRoom.current != null) underTheClock() else windowInsetsPadding(WindowInsets.safeDrawing)

/** A page under the home shell goes on behind the clock and Android's own buttons: only its sides keep clear of the camera. */
@Composable
internal fun Modifier.underTheClock(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
