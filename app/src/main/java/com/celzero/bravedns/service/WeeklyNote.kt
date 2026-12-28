/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.celzero.bravedns.R
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.ui.activity.AppLockActivity
import com.celzero.bravedns.util.Utilities
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Once a week, one line without a sound: what was blocked, and who tried most often. */
object WeeklyNote : KoinComponent {
    private const val WORK = "weekly_note"
    private const val CHANNEL = "weekly_note"
    private const val ID = 7107
    private val persistentState by inject<PersistentState>()
    private val lookups by inject<DnsLogRepository>()

    fun schedule(context: Context) {
        val work = WorkManager.getInstance(context)
        if (!persistentState.weeklyNote) {
            work.cancelUniqueWork(WORK)
            return
        }
        // at a time that suits the phone, as this is never urgent
        val request = PeriodicWorkRequestBuilder<Worker>(7, TimeUnit.DAYS)
            .setInitialDelay(7, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun turn(context: Context, on: Boolean) {
        persistentState.weeklyNote = on
        schedule(context)
    }

    /** Null when there is nothing worth a note. */
    internal suspend fun text(context: Context, now: Long = System.currentTimeMillis()): String? {
        if (!persistentState.logsEnabled) return null
        val since = now - TimeUnit.DAYS.toMillis(7)
        val blocked = lookups.countBlockedDnsSince(since)
        if (blocked == 0) return null
        val oldest = lookups.oldestTime() ?: return null
        // the log may be kept for less than a week, and then it does not know about the whole of it
        val days = TimeUnit.MILLISECONDS.toDays(now - maxOf(oldest, since) + TimeUnit.HOURS.toMillis(12)).toInt().coerceIn(1, 7)
        val top = lookups.getAllRecentlyBlockedDnsDomains(since).groupBy { SiteNames.companyOf(it.domain) }
            .mapValues { e -> e.value.sumOf { it.count } }.maxByOrNull { it.value }?.key
        val r = context.resources
        val head = if (days == 7) r.getQuantityString(R.plurals.mk_weekly, blocked, blocked) else r.getQuantityString(R.plurals.mk_weekly_days, blocked, blocked, days)
        return if (top == null) head else head + " " + r.getString(R.string.mk_weekly_top, top)
    }

    private suspend fun show(context: Context) {
        if (Utilities.isAtleastT() && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val text = text(context) ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Utilities.isAtleastO()) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.mk_weekly_title), NotificationManager.IMPORTANCE_LOW))
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        manager.notify(ID, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_icon)
            .setContentTitle(context.getString(R.string.mk_weekly_title))
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSilent(true).setAutoCancel(true).setLocalOnly(true)
            .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, AppLockActivity::class.java), flags))
            .addAction(0, context.getString(R.string.mk_weekly_off), PendingIntent.getBroadcast(context, 0, Intent(context, Off::class.java), flags))
            .build())
    }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            if (persistentState.weeklyNote) show(applicationContext)
            return Result.success()
        }
    }

    class Off : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            turn(context, false)
            context.getSystemService(NotificationManager::class.java).cancel(ID)
        }
    }
}
