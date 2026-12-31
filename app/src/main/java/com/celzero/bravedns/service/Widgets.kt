/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.net.VpnService
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.HomeScreenActivity
import com.celzero.bravedns.ui.activity.AppInfoActivity
import com.celzero.bravedns.ui.activity.AppLockActivity
import com.celzero.bravedns.ui.activity.MiscSettingsActivity
import com.celzero.bravedns.ui.activity.WidgetAppActivity
import com.celzero.bravedns.ui.compose.lines.Lane
import com.celzero.bravedns.ui.compose.lines.Lines
import com.celzero.bravedns.ui.compose.lines.Station
import com.celzero.bravedns.ui.compose.lines.stationsOf
import com.celzero.bravedns.ui.compose.simple.saidOf
import com.celzero.bravedns.util.AppLanguage
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import com.celzero.bravedns.util.Protocol
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.text.NumberFormat
import java.util.concurrent.TimeUnit

/** One kind of widget. Android wants a class for each. */
abstract class LaneWidget : AppWidgetProvider() {
    /** [height]: how tall it is in dp, 0 when the home screen does not say. */
    internal abstract suspend fun views(context: Context, id: Int, height: Int): RemoteViews

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ids.forEach { id ->
                    val height = manager.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0
                    manager.updateAppWidget(id, views(context.applicationContext, id, height))
                }
            } catch (e: Exception) {
                Logger.e(LOG_TAG_UI, "widget: ${e.message}", e)
            } finally {
                done.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) =
        onUpdate(context, manager, intArrayOf(id))
}

object Widgets : KoinComponent {
    private const val REST_MS = 2 * 60 * 1000L
    private val ALL = listOf(StatusWidget::class.java, BadgeWidget::class.java, TodayWidget::class.java, SwitchWidget::class.java, BreakWidget::class.java, AppWidget::class.java)
    private val persistentState by inject<PersistentState>()

    /** Costs next to nothing when there is no widget. */
    fun refresh(context: Context) {
        AppLanguage.apply(context.applicationContext)
        val manager = AppWidgetManager.getInstance(context) ?: return
        ALL.forEach { kind ->
            val ids = manager.getAppWidgetIds(ComponentName(context, kind))
            if (ids == null || ids.isEmpty()) return@forEach
            context.sendBroadcast(Intent(context, kind).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
        }
    }

    /** Draws the widgets anew when the app is left, from whichever of its screens: something may have been changed there. */
    fun watch(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        private var shown = 0
        override fun onActivityStarted(activity: Activity) { shown++ }
        override fun onActivityStopped(activity: Activity) { if (--shown <= 0) refresh(app) }
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })

    @Volatile private var drawnAt = 0L

    /** For places that run often anyway; Android's own timer for widgets would wake the phone. */
    fun refreshNowAndThen(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - drawnAt < REST_MS) return
        drawnAt = now
        refresh(context)
    }

    enum class Mood { ON, OFF, PAUSED, DOWN }

    internal fun moodOf(map: RoadMap, paused: Boolean): Mood = when {
        paused -> Mood.PAUSED
        !map.running -> Mood.OFF
        map.vpns.any { it.state == Road.State.DOWN } -> Mood.DOWN
        else -> Mood.ON
    }

    /** With a lock on the app nothing can be switched from outside of it. */
    private fun locked() = MiscSettingsActivity.BioMetricType.fromValue(persistentState.biometricAuthType).enabled()

    /** Whether [action] can be done right away; otherwise the app has something to ask or to say first. */
    internal fun may(context: Context, action: String): Boolean = !locked() && when (action) {
        WidgetTap.START -> !VpnNotice.isOwed(persistentState) && isPrepared(context)
        WidgetTap.STOP -> VpnController.isOn() && !VpnController.isAlwaysOn(context)
        WidgetTap.PAUSE -> VpnController.hasTunnel()
        WidgetTap.RESUME -> VpnController.isAppPaused()
        else -> VpnController.isOn()
    }

    private fun isPrepared(context: Context): Boolean = try {
        VpnService.prepare(context) == null
    } catch (e: Exception) {
        // another VPN app is locked in, or this device has no VPNs at all
        Logger.w(LOG_TAG_UI, "widget: cannot start the vpn: ${e.message}")
        false
    }

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    /** Does [action] without opening the app, or opens the app when that is not possible. */
    internal fun tap(context: Context, action: String, lane: String = ""): PendingIntent =
        if (!may(context, action)) open(context)
        else PendingIntent.getBroadcast(context, (action + lane).hashCode(), Intent(context, WidgetTap::class.java).setAction(action).putExtra(WidgetTap.LANE, lane), FLAGS)

    /** Opens the app, at [place] when it is given. The lock comes first. */
    internal fun open(context: Context, place: Int = 0): PendingIntent {
        val intent = Intent(context, AppLockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (place != 0) HomeScreenActivity.place(context, place).extras?.let(intent::putExtras)
        return PendingIntent.getActivity(context, place, intent, FLAGS)
    }

    internal fun openApp(context: Context, app: RoadApp): PendingIntent =
        if (locked()) open(context)
        else PendingIntent.getActivity(context, app.uid, Intent(context, AppInfoActivity::class.java).putExtra(Constants.INTENT_UID, app.uid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)

    internal fun chooseApp(context: Context, widget: Int): PendingIntent =
        PendingIntent.getActivity(context, widget, Intent(context, WidgetAppActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)
}

/** What a tap on a widget does. */
class WidgetTap : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext
        val done = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                // things may have changed since the widget was drawn
                if (Widgets.may(app, action)) act(app, action, intent.getStringExtra(LANE).orEmpty())
                Widgets.refresh(app)
            } catch (e: Exception) {
                Logger.e(LOG_TAG_UI, "widget: $action: ${e.message}", e)
            } finally {
                done.finish()
            }
        }
    }

    private suspend fun act(app: Context, action: String, lane: String) {
        when (action) {
            START -> VpnController.start(app)
            STOP -> VpnController.stop("widget", app)
            PAUSE -> VpnController.pauseApp()
            RESUME -> VpnController.resumeApp()
            MOVE -> if (!withContext(Dispatchers.IO) { SimpleMode.moveRest(lane) })
                Utilities.showToastUiCentered(app, app.getString(R.string.mk_vpn_failed), Toast.LENGTH_LONG)
        }
    }

    companion object {
        internal const val START = "start"
        internal const val STOP = "stop"
        internal const val PAUSE = "pause"
        internal const val RESUME = "resume"
        internal const val MOVE = "move"
        internal const val LANE = "lane"
    }
}

/** The lines from this phone to where everything goes, as on the home screen of the app. */
class StatusWidget : LaneWidget() {
    override suspend fun views(context: Context, id: Int, height: Int): RemoteViews =
        views(context, SimpleMode.read(), VpnController.isAppPaused(), height)

    companion object {
        private val ROWS = listOf(R.id.widget_row1, R.id.widget_row2, R.id.widget_row3)
        private val GROUNDS = listOf(R.id.widget_ground1, R.id.widget_ground2, R.id.widget_ground3)
        private val NAMES = listOf(R.id.widget_line1, R.id.widget_line2, R.id.widget_line3)
        /** what the title and the edges take, and one line */
        private const val AROUND_DP = 82
        private const val ROW_DP = 36

        internal fun views(context: Context, state: SimpleMode.State, paused: Boolean, height: Int = 0): RemoteViews {
            val r = context.resources
            val running = state.map.running && !paused
            val fits = if (height == 0) ROWS.size else ((height - AROUND_DP) / ROW_DP).coerceIn(1, ROWS.size)
            val stations = stationsOf(r, state.map, running, r.getString(if (paused) R.string.hero_paused else R.string.mk_road_off), fits)
            val views = RemoteViews(context.packageName, R.layout.widget_status)
            views.setTextViewText(R.id.widget_head, if (paused) r.getString(R.string.hero_paused) else saidOf(r, state, running).title)
            ROWS.forEachIndexed { i, row ->
                val s = stations.getOrNull(i)
                views.setViewVisibility(row, if (s == null) View.GONE else View.VISIBLE)
                if (s == null) return@forEachIndexed
                views.setInt(GROUNDS[i], "setColorFilter", s.ground.toArgb())
                views.setTextColor(NAMES[i], s.ink.toArgb())
                views.setTextViewText(NAMES[i], SpannableStringBuilder(s.name).apply {
                    setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (s.note.isNotEmpty()) append("  ").append(s.note)
                })
            }
            views.setImageViewBitmap(R.id.widget_lines, lines(r.displayMetrics.density, stations))
            val (action, icon, says) = when {
                paused -> Triple(WidgetTap.RESUME, R.drawable.widget_ic_play, R.string.notif_dialog_pause_dialog_positive)
                running -> Triple(WidgetTap.PAUSE, R.drawable.widget_ic_pause, R.string.mk_pause_15)
                else -> Triple(WidgetTap.START, R.drawable.widget_ic_power, R.string.home_dns_turn_on)
            }
            views.setImageViewResource(R.id.widget_button, icon)
            views.setContentDescription(R.id.widget_button, r.getString(says))
            views.setOnClickPendingIntent(R.id.widget_button, Widgets.tap(context, action))
            views.setOnClickPendingIntent(R.id.widget_root, Widgets.open(context))
            return views
        }

        /** From the middle of the left side to the middle of each row on the right. */
        private fun lines(density: Float, stations: List<Station>): Bitmap {
            val w = 64 * density
            val h = 46 * density * stations.size
            val picture = createBitmap(w.toInt(), h.toInt())
            val canvas = Canvas(picture)
            val thick = 9 * density
            stations.indices.reversed().forEach { i ->
                val s = stations[i]
                val from = h / 2 + (i - (stations.size - 1) / 2f) * thick * 1.15f
                val to = h * (i + 0.5f) / stations.size
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = thick
                    color = s.line.toArgb()
                    if (s.dotted) pathEffect = DashPathEffect(floatArrayOf(thick, thick * 0.8f), 0f)
                }
                canvas.drawPath(Path().apply { moveTo(0f, from); cubicTo(w * 0.55f, from, w * 0.45f, to, w, to) }, paint)
            }
            return picture
        }
    }
}

/** On or off, and a tap changes it. */
class BadgeWidget : LaneWidget() {
    override suspend fun views(context: Context, id: Int, height: Int): RemoteViews =
        views(context, Widgets.moodOf(Roads.read(), VpnController.isAppPaused()))

    companion object {
        internal fun views(context: Context, mood: Widgets.Mood): RemoteViews {
            val (icon, word, action) = when (mood) {
                Widgets.Mood.ON -> Triple(R.drawable.widget_badge_on, R.string.widget_on, WidgetTap.STOP)
                Widgets.Mood.DOWN -> Triple(R.drawable.widget_badge_down, R.string.widget_down, null)
                Widgets.Mood.PAUSED -> Triple(R.drawable.widget_badge_paused, R.string.hero_paused, WidgetTap.RESUME)
                Widgets.Mood.OFF -> Triple(R.drawable.widget_badge_off, R.string.mk_road_off, WidgetTap.START)
            }
            return RemoteViews(context.packageName, R.layout.widget_badge).apply {
                setImageViewResource(R.id.widget_icon, icon)
                setTextViewText(R.id.widget_head, context.getString(word))
                // what is wrong is told in the app
                setOnClickPendingIntent(R.id.widget_root, if (action == null) Widgets.open(context) else Widgets.tap(context, action))
            }
        }
    }
}

/** How much was held back in the last 24 hours. */
class TodayWidget : LaneWidget(), KoinComponent {
    private val counts by inject<LogActivityAggregator>()

    override suspend fun views(context: Context, id: Int, height: Int): RemoteViews {
        counts.restoreFromDatabase()
        val wall = counts.activity.value
        return views(context, counts.blockedCount24h(), wall.intervals.chunked(wall.intervals.size / BARS).map { part -> part.sumOf { it.blocked.coerceAtLeast(0) } })
    }

    companion object {
        private const val BARS = 8

        internal fun views(context: Context, blocked: Long, bars: List<Long>): RemoteViews = RemoteViews(context.packageName, R.layout.widget_today).apply {
            setTextViewText(R.id.widget_head, NumberFormat.getIntegerInstance().format(blocked))
            setImageViewBitmap(R.id.widget_bars, draw(context.resources.displayMetrics.density, bars, context.getColor(R.color.widget_ink)))
            setOnClickPendingIntent(R.id.widget_root, Widgets.open(context, R.id.summaryStatisticsFragment))
        }

        private fun draw(density: Float, bars: List<Long>, ink: Int): Bitmap {
            val gap = 5 * density
            val wide = 13 * density
            val h = 48 * density
            val picture = createBitmap(((wide + gap) * bars.size - gap).toInt(), h.toInt())
            val canvas = Canvas(picture)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
            val most = bars.max().coerceAtLeast(1)
            bars.forEachIndexed { i, n ->
                val x = i * (wide + gap)
                val tall = (h * n / most).coerceAtLeast(6 * density)
                canvas.drawRoundRect(x, h - tall, x + wide, h, 4 * density, 4 * density, paint)
            }
            return picture
        }
    }
}

/** Sends everything that has no line of its own over another line. */
class SwitchWidget : LaneWidget() {
    override suspend fun views(context: Context, id: Int, height: Int): RemoteViews = views(context, Roads.read())

    companion object {
        private val ROWS = listOf(R.id.widget_row1, R.id.widget_row2, R.id.widget_row3)
        private val ON = listOf(R.id.widget_on1, R.id.widget_on2, R.id.widget_on3)
        private val IDLE = listOf(R.id.widget_idle1, R.id.widget_idle2, R.id.widget_idle3)
        private val GROUNDS = listOf(R.id.widget_ground1, R.id.widget_ground2, R.id.widget_ground3)
        private val BARS = listOf(R.id.widget_bar1, R.id.widget_bar2, R.id.widget_bar3)
        private val ON_NAMES = listOf(R.id.widget_on_name1, R.id.widget_on_name2, R.id.widget_on_name3)
        private val NAMES = listOf(R.id.widget_name1, R.id.widget_name2, R.id.widget_name3)

        /** Two VPNs and the open internet. The VPN in use is always among them. */
        internal fun lanes(map: RoadMap): List<Road> {
            val shown = map.vpns.sortedBy { !it.takesRest }.take(ROWS.size - 1).map { it.id }
            return map.vpns.filter { it.id in shown } + listOfNotNull(map.outside)
        }

        internal fun views(context: Context, map: RoadMap): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_switch)
            val lanes = lanes(map)
            ROWS.indices.forEach { i ->
                val road = lanes.getOrNull(i)
                views.setViewVisibility(ROWS[i], if (road == null) View.GONE else View.VISIBLE)
                if (road == null) return@forEach
                val name = if (road.id == Roads.OUTSIDE) context.getString(R.string.lane_direct) else road.name
                val chosen = road.takesRest && map.running
                val color = Lines.fillOf(road.id).toArgb()
                views.setViewVisibility(ON[i], if (chosen) View.VISIBLE else View.GONE)
                views.setViewVisibility(IDLE[i], if (chosen) View.GONE else View.VISIBLE)
                views.setInt(GROUNDS[i], "setColorFilter", color)
                views.setInt(BARS[i], "setColorFilter", color)
                views.setTextViewText(ON_NAMES[i], name)
                views.setTextViewText(NAMES[i], name)
                views.setOnClickPendingIntent(ROWS[i], if (chosen) Widgets.open(context) else Widgets.tap(context, WidgetTap.MOVE, road.id))
            }
            return views
        }
    }
}

/** A pause of the usual length, and its end. */
class BreakWidget : LaneWidget() {
    override suspend fun views(context: Context, id: Int, height: Int): RemoteViews =
        views(context, Widgets.moodOf(Roads.read(), VpnController.isAppPaused()))

    companion object {
        internal fun views(context: Context, mood: Widgets.Mood): RemoteViews {
            val minutes = TimeUnit.MILLISECONDS.toMinutes(PauseTimer.DEFAULT_PAUSE_TIME_MS).toInt()
            val r = context.resources
            val (icon, word, action) = when (mood) {
                Widgets.Mood.PAUSED -> Triple(R.drawable.widget_ic_play, r.getString(R.string.notif_dialog_pause_dialog_positive), WidgetTap.RESUME)
                Widgets.Mood.OFF -> Triple(R.drawable.widget_ic_power, r.getString(R.string.home_dns_turn_on), WidgetTap.START)
                else -> Triple(R.drawable.widget_ic_pause, r.getQuantityString(R.plurals.pause_minutes, minutes, minutes), WidgetTap.PAUSE)
            }
            return RemoteViews(context.packageName, R.layout.widget_break).apply {
                setImageViewResource(R.id.widget_icon, icon)
                setTextViewText(R.id.widget_head, word)
                if (action == WidgetTap.PAUSE) setContentDescription(R.id.widget_root, r.getString(R.string.mk_pause_15))
                setOnClickPendingIntent(R.id.widget_root, Widgets.tap(context, action))
            }
        }
    }
}

/** The line of one app. */
class AppWidget : LaneWidget() {
    override suspend fun views(context: Context, id: Int, height: Int): RemoteViews {
        // by its own name, as apps that share an id count as one in most places
        val wanted = chosen(context, id)
        val app = FirewallManager.getAppInfoSnapshot().values.firstOrNull { it.packageName == wanted && it.uid > 0 && it.tombstoneTs <= 0L }?.let { RoadApp(it.uid, it.packageName, it.appName) }
        return if (app == null) empty(context, id) else views(context, app, wayOf(Roads.read(), VpnController.isAppPaused(), app.uid))
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        notes(context).edit { ids.forEach { remove(it.toString()) } }
    }

    companion object {
        private fun notes(context: Context) = context.getSharedPreferences("app_widgets", Context.MODE_PRIVATE)

        private fun chosen(context: Context, id: Int): String? = notes(context).getString(id.toString(), null)

        internal fun choose(context: Context, id: Int, packageName: String) = notes(context).edit { putString(id.toString(), packageName) }

        /** [lane]: whose colour it has, [Lane.NONE] for red. [note]: what it says, or null for the name of the VPN. */
        internal data class Way(val lane: String, val note: Int?)

        /** What becomes of the connections of an app right now, not what was chosen for it. */
        internal suspend fun wayOf(map: RoadMap, paused: Boolean, uid: Int): Way {
            if (!map.running) return Way(Roads.OUTSIDE, R.string.hero_off)
            // whoever is blocked stays blocked during a pause
            if (FirewallManager.connectionStatus(uid) == FirewallManager.ConnectionStatus.BOTH) return Way(Lane.NONE, R.string.lane_offline)
            if (paused) return Way(Roads.OUTSIDE, R.string.hero_paused)
            if (FirewallManager.appStatus(uid) == FirewallManager.FirewallStatus.EXCLUDE) return Way(Roads.OUTSIDE, R.string.lane_direct)
            // the same rules that every connection is checked against
            val allowed = RouteWatch.allowed(RouteWatch.Connection(uid, Protocol.TCP.protocolType, emptyList(), "", 0))
            val own = ProxyManager.getProxyIdsForApp(uid).toList()
            // its own come first, and one that is down is passed over
            val vpns = map.vpns.filter { it.id in allowed && it.state != Road.State.OFF }.sortedBy { v -> own.indexOf(v.id).let { if (it < 0) own.size else it } }
            vpns.firstOrNull { it.state == Road.State.RUNS }?.let { return Way(it.id, null) }
            vpns.firstOrNull { it.state == Road.State.STARTING }?.let { return Way(it.id, R.string.mk_road_starting) }
            return when {
                Roads.OUTSIDE !in allowed -> Way(Lane.NONE, R.string.lane_down_waits)
                vpns.isNotEmpty() -> Way(Lane.NONE, R.string.lane_down_out)
                else -> Way(Roads.OUTSIDE, R.string.lane_direct)
            }
        }

        internal fun views(context: Context, app: RoadApp, way: Way): RemoteViews = RemoteViews(context.packageName, R.layout.widget_app).apply {
            val icon = (context.resources.displayMetrics.density * 48).toInt()
            setImageViewBitmap(R.id.widget_icon, Utilities.getIcon(context, app.packageName, app.name)?.toBitmap(icon, icon))
            setInt(R.id.widget_ground1, "setColorFilter", if (way.lane == Lane.NONE) context.getColor(R.color.widget_red) else Lines.fillOf(way.lane).toArgb())
            setTextViewText(R.id.widget_head, app.name)
            setTextViewText(R.id.widget_body, way.note?.let(context::getString) ?: Roads.nameOf(way.lane))
            setOnClickPendingIntent(R.id.widget_root, Widgets.openApp(context, app))
        }

        private fun empty(context: Context, id: Int) = RemoteViews(context.packageName, R.layout.widget_app).apply {
            setImageViewResource(R.id.widget_icon, R.drawable.widget_ic_phone)
            setOnClickPendingIntent(R.id.widget_root, Widgets.chooseApp(context, id))
        }
    }
}
