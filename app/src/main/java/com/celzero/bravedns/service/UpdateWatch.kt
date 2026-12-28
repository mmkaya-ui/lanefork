/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import android.content.Context
import android.content.pm.PackageManager
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Which companies an app talks to since its last update that it did not talk to before. */
object UpdateWatch : KoinComponent {
    data class News(val app: RoadApp, val updatedAt: Long, val companies: Map<String, List<String>>)

    /** [knownDays]: how many days before today the log reaches back. */
    data class Report(val news: List<News>, val knownDays: Int)

    // an app that was hardly used before its update would look as if everything were new
    private const val MIN_DAYS_BEFORE = 3L
    private const val MIN_NAMES_BEFORE = 5
    private const val MAX_NAMES = 2000

    private val lookups by inject<DnsLogRepository>()

    suspend fun read(context: Context): Report = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val since = lookups.oldestTime() ?: return@withContext Report(emptyList(), 0)
        val news = Roads.apps().mapNotNull { app ->
            val updated = updateOf(context, app) ?: return@mapNotNull null
            if (updated - since < TimeUnit.DAYS.toMillis(MIN_DAYS_BEFORE)) return@mapNotNull null
            val before = lookups.namesOf(app.uid, since, updated, MAX_NAMES)
            val after = lookups.namesOf(app.uid, updated, now, MAX_NAMES)
            val fresh = compare(before, after)
            if (fresh.isEmpty()) null else News(app, updated, fresh)
        }.sortedByDescending { it.updatedAt }
        Report(news, TimeUnit.MILLISECONDS.toDays(now - since).toInt())
    }

    /** New companies with the names that gave them away. */
    internal fun compare(before: List<String>, after: List<String>): Map<String, List<String>> {
        if (before.size < MIN_NAMES_BEFORE) return emptyMap()
        val known = before.map(SiteNames::companyOf).toSet()
        return after.distinct().groupBy(SiteNames::companyOf).filterKeys { it !in known }.toSortedMap()
    }

    /** Null when the app was never updated since it was installed. */
    private fun updateOf(context: Context, app: RoadApp): Long? =
        try {
            val info = context.packageManager.getPackageInfo(app.packageName, 0)
            info.lastUpdateTime.takeIf { it > info.firstInstallTime }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
}
