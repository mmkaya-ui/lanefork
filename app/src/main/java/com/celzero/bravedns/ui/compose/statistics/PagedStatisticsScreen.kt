// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.statistics

import com.celzero.bravedns.ui.compose.simple.LaneIcons
import com.celzero.bravedns.ui.compose.simple.EmptyNote
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.celzero.bravedns.ui.compose.themeColor
import com.celzero.bravedns.ui.compose.utilities.utilityTextStyle
import com.celzero.bravedns.ui.compose.utilities.utilityDimensionSp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.appdetails.AppConnectionsPresenter

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PagedStatisticsScreen(title: String, subtitle: String?, empty: Boolean,
    presenter: AppConnectionsPresenter?, chips: @Composable () -> Unit = {},
    extraCount: Int = 0, extraRow: @Composable (Int) -> Unit = {},
    selectableTitle: Boolean = false) {
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val titleStyle = MaterialTheme.typography.headlineSmall
    Surface {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.fillMaxWidth().padding(15.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (selectableTitle) {
                        // Domain connection headings were selectable in the original TextView.
                        SelectionContainer(Modifier.weight(1f)) { Text(title, Modifier.padding(horizontal = 5.dp, vertical = 10.dp).semantics { heading() }, color = MaterialTheme.colorScheme.onSurface, style = titleStyle) }
                    } else {
                        Text(title, Modifier.weight(1f).padding(horizontal = 5.dp, vertical = 10.dp).semantics { heading() }, color = MaterialTheme.colorScheme.onSurface, style = titleStyle)
                    }
                    if (subtitle != null) Text(subtitle, Modifier.padding(horizontal = 12.dp), color = themeColor(R.attr.primaryLightColorText), style = utilityTextStyle(size = utilityDimensionSp(context, R.dimen.default_font_text_view)))
                }
                chips()
            }
            // nothing counted is no fault, so it does not say that something went wrong
            if (empty) EmptyNote(LaneIcons.Lines, stringResource(R.string.no_stats_available), Modifier.testTag("statistics_empty"), stringResource(R.string.mk_stats_empty))
            else LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("statistics_list"), state = listState) {
                // Pending pages have no header placeholders that could clamp a restored row index.
                presenter?.let { rows -> items(rows.itemCount) { rows.RowAt(it) } }
                items(extraCount) { extraRow(it) }
            }
        }
    }
}
