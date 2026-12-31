/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import androidx.paging.PagingSource
import com.celzero.bravedns.database.ConnectionTracker
import com.celzero.bravedns.database.ConnectionTrackerDAO
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** What went where lately, newest first: connections, and names that were refused before there was one. */
object LastSeen : KoinComponent {
    enum class Which { ALL, BLOCKED, LINES }

    /** [lane]: the VPN that carried it, or [Roads.OUTSIDE]. [why]: what held it back, null when it went through. [times]: how often in a row of the same. */
    data class Seen(val uid: Int, val packageName: String, val app: String, val target: String, val lane: String, val laneName: String, val why: WhyBlocked.Item?, val at: Long, val times: Int = 1)

    private const val SHOWN = 60
    private const val LOOKED_AT = 300
    private const val LOOKUPS_MS = 60 * 60 * 1000L

    private val connections by inject<ConnectionTrackerDAO>()
    private val lookups by inject<DnsLogRepository>()

    suspend fun read(which: Which): List<Seen> = withContext(Dispatchers.IO) {
        val seen = newest(if (which == Which.BLOCKED) connections.getBlockedConnections() else connections.getConnectionTrackerByName()).map(::seen)
        val refused = if (which == Which.LINES) emptyList()
            else lookups.getBlockedDnsLogsSince(System.currentTimeMillis() - LOOKUPS_MS).take(LOOKED_AT).map { seen(WhyBlocked.row(it)) }
        pick(if (which == Which.LINES) seen.filter { it.lane != Roads.OUTSIDE && it.why == null } else seen + refused)
    }

    private suspend fun newest(all: PagingSource<Int, ConnectionTracker>): List<ConnectionTracker> =
        (all.load(PagingSource.LoadParams.Refresh(null, LOOKED_AT, false)) as? PagingSource.LoadResult.Page)?.data.orEmpty()

    /** An app often asks for the same thing many times: that is one row, at the time of the last one. */
    internal fun pick(all: List<Seen>): List<Seen> =
        all.groupBy { listOf(it.uid, it.target, it.lane, it.why != null) }.values
            .map { same -> same.maxBy { it.at }.copy(times = same.size) }
            .sortedByDescending { it.at }.take(SHOWN)

    internal fun seen(c: ConnectionTracker): Seen {
        val row = WhyBlocked.row(c)
        val lane = c.proxyDetails.takeIf { it.startsWith(ID_WG_BASE) }
        return Seen(row.uid, row.packageName, row.name, row.item.target, lane ?: Roads.OUTSIDE, lane?.let { Roads.nameOf(it) }.orEmpty(), row.item.takeIf { c.isBlocked }, c.timeStamp)
    }

    private fun seen(row: WhyBlocked.Row) = Seen(row.uid, row.packageName, row.name, row.item.target, Roads.OUTSIDE, "", row.item, row.item.last)
}
