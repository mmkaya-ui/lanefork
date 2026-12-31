// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.chrome

import com.celzero.bravedns.ui.compose.simple.onItsSide
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsBottomHeight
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

/** Home-only policy; nested ComposeView propagation has a pending synthetic bridge test. */
internal val LocalHomeNavigationReserved = staticCompositionLocalOf { false }

/** Keep legacy standalone spacing; the Home shell already reserves its entire navigation bar. */
@Composable
internal fun homeNavigationClearance(legacyPadding: Dp, contentGap: Dp = 0.dp): Dp =
    if (LocalHomeNavigationReserved.current) contentGap else legacyPadding

/** The destination owns only the viewport above the measured navigation bar and system strip. */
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
    // One structure for all cases: a page that got another place in it would lose its Fragment, and stay empty.
    Row(modifier.fillMaxSize().background(themeColor(R.attr.background))) {
        if (beside) HomeSideNavigation(selectedItem, anchors, WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start), onSelect)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().testTag("root_content_viewport")
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + if (beside) WindowInsetsSides.End else WindowInsetsSides.Horizontal))
                .consumeWindowInsets(bottomInsets)) {
                CompositionLocalProvider(LocalHomeNavigationReserved provides true) { content() }
            }
            if (showNavigation && !beside) HomeBottomNavigation(selectedItem, anchors, windowInsets = bottomInsets, onSelect = onSelect)
            else Spacer(Modifier.windowInsetsBottomHeight(bottomInsets))
        }
    }
}
