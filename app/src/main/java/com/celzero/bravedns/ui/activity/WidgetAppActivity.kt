/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.AppWidget
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.Widgets
import com.celzero.bravedns.ui.compose.simple.AppIcon
import com.celzero.bravedns.ui.compose.simple.PageTitle
import com.celzero.bravedns.ui.compose.simple.PlainCard
import com.celzero.bravedns.ui.compose.themeColor

/** Which app a widget is about. The home screen of the phone opens this when it places one. */
class WidgetAppActivity : PlainActivity() {
    private val widget by lazy { intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // without an answer the widget is not placed
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        // any app can open this screen
        val ours = AppWidgetManager.getInstance(this)?.getAppWidgetIds(ComponentName(this, AppWidget::class.java)) ?: intArrayOf()
        if (widget !in ours) finish()
    }

    @Composable
    override fun Content() {
        val apps by produceState(emptyList<RoadApp>()) { value = Roads.apps() }
        WidgetAppContent(apps, ::choose)
    }

    private fun choose(app: RoadApp) {
        AppWidget.choose(this, widget, app.packageName)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        Widgets.refresh(applicationContext)
        finish()
    }
}

@Composable
internal fun WidgetAppContent(apps: List<RoadApp>, onChoose: (RoadApp) -> Unit) {
    Surface(Modifier.fillMaxSize(), color = themeColor(R.attr.background)) {
        LazyColumn(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { PageTitle(stringResource(R.string.widget_pick)) }
            items(apps, key = { it.uid }) { app ->
                PlainCard(Modifier.padding(horizontal = 16.dp).testTag("widget_app_${app.uid}"), { onChoose(app) }) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        AppIcon(app, 36.dp)
                        Text(app.name, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
