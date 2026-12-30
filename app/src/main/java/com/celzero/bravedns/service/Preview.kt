/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.database.ConnectionTrackerRepository
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.database.SeenWay
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** What a change would have meant for the last 24 hours, counted in the logs on this phone. */
object Preview : KoinComponent {
    /** [times]: connections it would have touched; [apps]: how many apps they came from. */
    data class Effect(val times: Int, val apps: Int)

    private val persistentState by inject<PersistentState>()
    private val connections by inject<ConnectionTrackerRepository>()
    private val lookups by inject<DnsLogRepository>()

    /** Null when the logs cannot tell. */
    suspend fun of(o: PlainWords.Order, map: RoadMap): Effect? = withContext(Dispatchers.IO) {
        if (!persistentState.logsEnabled) return@withContext null
        val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        val passed = connections.waysSince(since, blocked = false)
        val held = connections.waysSince(since, blocked = true) + lookups.blockedSince(since)
        count(o, map, passed, held)
    }

    /** Connections of an app in the last 24 hours. */
    suspend fun ofApp(uid: Int): Effect? = passed { it.uid == uid }

    /** Connections to a website in the last 24 hours. */
    suspend fun ofSite(name: String): Effect? = passed { it.isOn(listOf(name)) }

    private suspend fun passed(which: (SeenWay) -> Boolean): Effect? = withContext(Dispatchers.IO) {
        if (!persistentState.logsEnabled) return@withContext null
        connections.waysSince(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1), blocked = false).filter(which).effect()
    }

    /** [passed]: what got through; [held]: what was blocked. */
    internal fun count(o: PlainWords.Order, map: RoadMap, passed: List<SeenWay>, held: List<SeenWay>): Effect? {
        val what = o.what
        val mine: (SeenWay) -> Boolean = when (what) {
            is PlainWords.What.App -> { w -> w.uid == what.app.uid }
            is PlainWords.What.Site -> { w -> w.isOn(what.names) }
        }
        // an app that is kept outside leaves no trace here, which is not the same as "it did nothing"
        if (what is PlainWords.What.App && passed.none(mine) && held.none(mine)) return null
        return when (o.verb) {
            PlainWords.Verb.BLOCK -> passed.filter(mine)
            PlainWords.Verb.ALLOW -> held.filter(mine)
            PlainWords.Verb.SEND -> {
                val to = o.road ?: map.roads.firstOrNull { it.takesRest }?.id ?: Roads.OUTSIDE
                passed.filter { mine(it) && roadOf(it, map) != to }
            }
        }.effect()
    }

    private fun roadOf(w: SeenWay, map: RoadMap): String = map.vpns.firstOrNull { it.id == w.road }?.id ?: Roads.OUTSIDE

    /** A rule for a website holds for everything below it too. One address can have several names. */
    private fun SeenWay.isOn(sites: List<String>): Boolean =
        name.split(',').any { n -> n.trim().trimEnd('.').lowercase().let { asked -> sites.any { asked == it || asked.endsWith(".$it") } } }

    private fun List<SeenWay>.effect() = Effect(sumOf { it.times }, map { it.uid }.distinct().size)
}
