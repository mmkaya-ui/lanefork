// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.celzero.bravedns.ui.compose.about

import com.celzero.bravedns.ui.compose.chrome.pageInsets
import com.celzero.bravedns.ui.compose.controls.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.chrome.homeNavigationClearance
import com.celzero.bravedns.ui.compose.simple.Chevron
import com.celzero.bravedns.ui.compose.simple.Group
import com.celzero.bravedns.ui.compose.simple.MenuRow
import com.celzero.bravedns.ui.compose.simple.PageTitle
import com.celzero.bravedns.ui.compose.simple.PlainCard
import com.celzero.bravedns.ui.compose.themeColor
import com.celzero.bravedns.ui.compose.utilities.utilityDimensionSp
import com.celzero.bravedns.ui.compose.utilities.utilityTextStyle
import androidx.compose.ui.platform.LocalContext
import com.celzero.bravedns.ui.compose.wireguard.WgControlState

@Composable
fun AboutContent(b: AboutState) {
    Surface(color = themeColor(R.attr.background)) {
        // Home consumes its reserved insets; standalone hosts still need every safe edge.
        LazyColumn(Modifier.fillMaxSize()
            .pageInsets()
            .testTag("about"), contentPadding = PaddingValues(bottom = homeNavigationClearance(60.dp))) {
            item { AboutHeader(b) }
            item { AboutIntroduction() }
            item { AboutQuickActions(b) }
            item { AboutGroup(R.string.about_app, b.aboutAppContributors, b.aboutGithub, b.aboutPrivacy, b.aboutLicences) }
            item { AboutGroup(R.string.about_settings, b.aboutAppInfo, b.aboutVpnProfile, b.aboutAppNotification) }
            item { AboutGroup(R.string.title_statistics, b.aboutStats, b.aboutProc, b.aboutStackTrace, b.aboutMemoryProfile, b.aboutDbStats, b.aboutConsoleLogs, b.aboutEventLogs) }
            item { AboutFooter(b) }
        }
    }
}

@Composable
internal fun AboutHeader(b: AboutState) {
    PageTitle(stringResource(R.string.app_name), Modifier.clickable { b.fhsTitleRethink.performClick() }.testTag("about.title"),
        stringResource(R.string.about_multi_tagline))
}

@Composable
internal fun AboutIntroduction() {
    PlainCard(Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.about_multi_intro), Modifier.testTag("about.description.intro"), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.about_multi_credits), Modifier.padding(top = 16.dp).testTag("about.description.authors"),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun AboutQuickActions(b: AboutState) {
    val report = b.aboutCrashLog
    if (!report.isVisible) return
    val busy = b.progressLayout.isVisible
    MenuRow(report.text.toString(), stringResource(if (busy) R.string.collecting_logs_progress_text else R.string.about_share_logs_desc),
        report.imageResource?.let { painterResource(it) }, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).testTag("about.report"), help = false,
        end = { if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else Chevron() },
        onClick = if (report.isEnabled && report.isClickable) ({ report.performClick() }) else null)
}

@Composable
private fun AboutGroup(title: Int, vararg rows: WgControlState) {
    Group(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), stringResource(title)) {
        rows.filter { it.isVisible }.forEach { row ->
            MenuRow(row.text.toString(), null, row.imageResource?.let { painterResource(it) }, help = false,
                onClick = if (row.isEnabled && row.isClickable) ({ row.performClick() }) else null)
        }
    }
}

@Composable
private fun AboutFooter(b: AboutState) {
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, themeColor(R.attr.colorSurfaceContainer).copy(alpha = .55f), Color.Transparent)))
        .padding(top = 36.dp, bottom = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SelectionContainer {
            Text(b.aboutAppVersion.text.toString(), Modifier.fillMaxWidth().padding(top = 28.dp, start = 16.dp, end = 16.dp).alpha(.88f),
                color = themeColor(R.attr.primaryLightColorText),
                style = utilityTextStyle(size = utilityDimensionSp(LocalContext.current, R.dimen.small_font_text_view), family = "monospace", lineExtraDp = 4f), textAlign = TextAlign.Center)
        }
        Text(b.aboutLicense.text.toString(), Modifier.fillMaxWidth().padding(horizontal = 16.dp).alpha(.88f).clickable { b.aboutLicense.performClick() }.padding(top = 8.dp),
            style = utilityTextStyle(size = utilityDimensionSp(LocalContext.current, R.dimen.small_font_text_view), family = "monospace"), color = themeColor(R.attr.primaryLightColorText), textAlign = TextAlign.Center)
    }
}
