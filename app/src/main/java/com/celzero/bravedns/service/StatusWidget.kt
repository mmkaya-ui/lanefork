/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.activity.AppLockActivity
import com.celzero.bravedns.ui.compose.lines.Lines
import com.celzero.bravedns.ui.compose.simple.statusOf
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What the simple view says, and up to three VPNs in their colours, on the home screen of the phone. */
class StatusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                draw(context.applicationContext, manager, ids)
            } catch (e: Exception) {
                Logger.e(LOG_TAG_UI, "widget: ${e.message}", e)
            } finally {
                done.finish()
            }
        }
    }

    companion object {
        private const val REST_MS = 10 * 60 * 1000L
        private val ROWS = listOf(R.id.widget_line1, R.id.widget_line2, R.id.widget_line3)

        /** Costs nothing when there is no widget. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, StatusWidget::class.java))
            if (ids == null || ids.isEmpty()) return
            context.sendBroadcast(Intent(context, StatusWidget::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
        }

        @Volatile private var drawnAt = 0L

        /** For places that run often anyway; Android's own timer for widgets would wake the phone. */
        fun refreshNowAndThen(context: Context) {
            val now = SystemClock.elapsedRealtime()
            if (now - drawnAt < REST_MS) return
            drawnAt = now
            refresh(context)
        }

        private suspend fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val views = views(context, SimpleMode.read())
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        internal fun views(context: Context, state: SimpleMode.State): RemoteViews {
            val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val status = statusOf(context.resources, state, state.map.running)
            val views = RemoteViews(context.packageName, R.layout.widget_status)
            views.setTextViewText(R.id.widget_head, status.head)
            views.setTextViewText(R.id.widget_body, status.body)
            val used = state.map.vpns.filter { it.state != Road.State.OFF }
            ROWS.forEachIndexed { i, row ->
                val road = used.getOrNull(i)
                views.setViewVisibility(row, if (road == null) View.GONE else View.VISIBLE)
                if (road == null) return@forEachIndexed
                val word = when (road.state) {
                    Road.State.RUNS -> R.string.mk_road_runs
                    Road.State.STARTING -> R.string.mk_road_starting
                    else -> if (road.waits) R.string.mk_road_down_waits else R.string.mk_road_down_out
                }
                views.setTextViewText(row, "● ${road.name}  ${context.getString(word)}")
                views.setTextColor(row, Lines.colorOf(road.id, dark).toArgb())
            }
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0,
                Intent(context, AppLockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            return views
        }
    }
}
