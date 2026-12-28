/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import com.celzero.bravedns.util.Utilities.isAtleastQ
import java.util.concurrent.ConcurrentHashMap

/**
 * Which apps are on the screen, for the rule "block any app not in use".
 *
 * Read from Android's own usage log, which the user allows under "Usage access". Rethink used an
 * accessibility service, which can read everything on the screen and which Play Protect refuses in
 * apps from outside a store. The log is read only when the rule has to judge a connection, so it
 * costs nothing in between.
 */
object ForegroundApps {
    private const val FIRST_LOOK_BACK_MS = 12 * 60 * 60 * 1000L
    // events can be logged a moment late: look a little further back than the last read
    private const val OVERLAP_MS = 2_000L
    private const val RECHECK_VISIBLE_MS = 3_000L
    private const val RECHECK_HIDDEN_MS = 300L

    data class Event(val time: Long, val pkg: String, val activity: String, val shown: Boolean)

    private val shown = HashMap<Pair<String, String>, Long>()
    private val hidden = HashMap<Pair<String, String>, Long>()
    private val uids = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var lastReadMs = 0L

    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode =
            try {
                if (isAtleastQ()) {
                    ops.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
                } else {
                    @Suppress("DEPRECATION")
                    ops.checkOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
                }
            } catch (_: Exception) {
                AppOpsManager.MODE_ERRORED
            }
        return mode == AppOpsManager.MODE_ALLOWED ||
            (mode == AppOpsManager.MODE_DEFAULT &&
                context.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                    PackageManager.PERMISSION_GRANTED)
    }

    /** True when an app of [uid] is on the screen. */
    fun isShown(context: Context, uid: Int, now: Long = System.currentTimeMillis()): Boolean {
        val age = now - lastReadMs
        val fresh = age in 0..(if (uids.contains(uid)) RECHECK_VISIBLE_MS else RECHECK_HIDDEN_MS)
        if (!fresh) read(context, now)
        return uids.contains(uid)
    }

    @Synchronized
    private fun read(context: Context, now: Long) {
        val from = if (lastReadMs in 1..now) lastReadMs - OVERLAP_MS else now - FIRST_LOOK_BACK_MS
        val stats = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        val log =
            try {
                stats?.queryEvents(from, now)
            } catch (_: Exception) {
                null // the phone is locked after a restart
            } ?: return
        val events = ArrayList<Event>()
        val e = UsageEvents.Event()
        // from Android 10 an app stays "shown" under another app's dialog, until it is stopped
        val gone = if (isAtleastQ()) UsageEvents.Event.ACTIVITY_STOPPED else 2 // MOVE_TO_BACKGROUND
        while (log.getNextEvent(e)) {
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                1 -> events.add(Event(e.timeStamp, pkg, e.className.orEmpty(), shown = true)) // ACTIVITY_RESUMED
                gone -> events.add(Event(e.timeStamp, pkg, e.className.orEmpty(), shown = false))
            }
        }
        val now2 = apply(events).mapNotNullTo(HashSet()) { uidOf(context, it) }
        uids.retainAll(now2)
        uids.addAll(now2)
        lastReadMs = now
    }

    /** Takes in [events], in any order and also twice, and returns the packages now on the screen. */
    @Synchronized
    fun apply(events: List<Event>): Set<String> {
        for (e in events) {
            val key = e.pkg to e.activity
            val into = if (e.shown) shown else hidden
            into[key] = maxOf(into[key] ?: 0L, e.time)
        }
        shown.entries.removeAll { (key, at) -> (hidden[key] ?: -1L) >= at }
        hidden.keys.retainAll { (hidden[it] ?: 0L) >= (hidden.values.maxOrNull() ?: 0L) - 60_000L }
        return shown.keys.mapTo(HashSet()) { it.first }
    }

    private fun uidOf(context: Context, pkg: String): Int? =
        try {
            context.packageManager.getPackageUid(pkg, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    @Synchronized
    fun reset() {
        shown.clear()
        hidden.clear()
        uids.clear()
        lastReadMs = 0L
    }
}
