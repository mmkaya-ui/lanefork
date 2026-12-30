/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Asks GitHub once a week which version is the latest and says so if it is newer than this one.
 * It downloads and installs nothing. The edition for Google Play has none of this, as Google
 * Play updates it.
 */
object NewVersion : KoinComponent {
    private const val LATEST = "https://github.com/mmkaya-ui/lanefork/releases/latest"
    private const val TAG = "/releases/tag/"
    private const val WORK = "new_version"
    private const val ID = 7108
    private const val TIMEOUT_MS = 15_000
    private const val TRIES = 3
    private val NUMBER = Regex("v?(\\d{1,6}(?:\\.\\d{1,6}){0,3})")
    private val persistentState get() = getKoin().get<PersistentState>()

    /** The newer version to tell about, null when there is none or the user said "not now" to it. */
    fun waiting(): String? = persistentState.newestVersion.takeIf {
        BuildConfig.UPDATE_NOTICE && persistentState.versionNote && it != persistentState.versionLater && isNewer(it, BuildConfig.VERSION_NAME)
    }

    fun later() {
        persistentState.versionLater = persistentState.newestVersion
    }

    /** Opens the page of the latest version. The address is ours, whatever GitHub answered. */
    fun page() = Intent(Intent.ACTION_VIEW, LATEST.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun schedule(context: Context) {
        val work = WorkManager.getInstance(context)
        if (!BuildConfig.UPDATE_NOTICE || !persistentState.versionNote) {
            work.cancelUniqueWork(WORK)
            return
        }
        // who has just installed it needs no look on the same day
        val request = PeriodicWorkRequestBuilder<Worker>(7, TimeUnit.DAYS)
            .setInitialDelay(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun turn(context: Context, on: Boolean) {
        persistentState.versionNote = on
        schedule(context)
    }

    /** "0.91" of "v0.91"; null for anything else, such as a test version. */
    internal fun numberOf(tag: String): String? = NUMBER.matchEntire(tag)?.groupValues?.get(1)

    internal fun isNewer(version: String, than: String): Boolean {
        val a = numberOf(version)?.split('.')?.map { it.toInt() } ?: return false
        val b = numberOf(than.substringBefore('-'))?.split('.')?.map { it.toInt() } ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    /** The page of the latest version only forwards to that version, so its address is the whole answer. */
    internal fun ask(address: String = LATEST): String? {
        val conn = URL(address).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "HEAD"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            // by default Android names the phone here
            conn.setRequestProperty("User-Agent", "Lanefork")
            if (conn.responseCode !in 300..399) throw IOException("answered ${conn.responseCode}")
            return numberOf(conn.getHeaderField("Location").orEmpty().substringAfter(TAG, ""))
        } finally {
            conn.disconnect()
        }
    }

    /** One silent notification per version. */
    internal fun found(context: Context, version: String?) {
        if (version == null || version == persistentState.newestVersion) return
        persistentState.newestVersion = version
        if (waiting() == null) return
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        QuietNote.show(
            context, WORK, ID, context.getString(R.string.mk_version_title),
            context.getString(R.string.mk_version_out, version) + " " + context.getString(R.string.mk_version_have, BuildConfig.VERSION_NAME),
            PendingIntent.getActivity(context, ID, page(), flags), Off::class.java
        )
    }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            if (!BuildConfig.UPDATE_NOTICE || !persistentState.versionNote) return@withContext Result.success()
            try {
                found(applicationContext, ask())
                Result.success()
            } catch (_: IOException) {
                if (runAttemptCount < TRIES) Result.retry() else Result.success()
            }
        }
    }

    class Off : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            turn(context, false)
            QuietNote.remove(context, ID)
        }
    }
}
