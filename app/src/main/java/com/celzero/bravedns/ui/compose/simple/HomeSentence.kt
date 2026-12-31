/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.content.res.Resources
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads

/** A piece of the sentence. [road]: where it goes, for words that name an app, a website or a VPN. */
internal data class Word(val text: String, val road: Road? = null)

/** Names per road before the rest is only counted. */
private const val NAMES = 2

/** Where everything goes, as one sentence: what most things do comes first, then what differs. */
internal fun sentenceOf(r: Resources, map: RoadMap): List<Word> {
    val rest = map.roads.firstOrNull { it.takesRest } ?: map.outside ?: return emptyList()
    val special = map.roads.filter { it.id != rest.id && (it.id == Roads.OUTSIDE || it.state != Road.State.OFF) && (it.apps.isNotEmpty() || it.sites.isNotEmpty()) }.sortedBy { it.id == Roads.OUTSIDE }
    val said = mutableListOf<List<Word>>()
    if (rest.id != Roads.OUTSIDE) said += fill(r.getString(by(rest, R.string.mk_say_all, R.string.mk_say_all_waits, R.string.mk_say_all_around)), listOf(Word(rest.name, rest)))
    special.forEach { road ->
        val n = road.apps.size + road.sites.size
        val who = names(r, road)
        said += if (road.id == Roads.OUTSIDE) fill(r.getQuantityString(R.plurals.mk_say_outside, n), who)
        else fill(r.getQuantityString(by(road, R.plurals.mk_say_some, R.plurals.mk_say_some_wait, R.plurals.mk_say_some_around), n), who, listOf(Word(road.name, road)))
    }
    if (rest.id == Roads.OUTSIDE) {
        val direct = listOf(Word(r.getString(R.string.mk_say_straight), rest))
        said += fill(r.getString(if (said.isEmpty()) R.string.mk_say_all_out else R.string.mk_say_rest_out), direct)
    }
    if (special.all { it.apps.size + it.sites.size == 1 }) return join(r, said) + Word(".")
    // several names in a row, each with commas of their own, are easier to read as short sentences
    return said.flatMapIndexed { i, part ->
        val first = part.first()
        val start = if (first.road == null) listOf(first.copy(text = first.text.replaceFirstChar { it.titlecase(androidx.core.os.ConfigurationCompat.getLocales(r.configuration)[0] ?: java.util.Locale.getDefault()) })) + part.drop(1) else part
        (if (i == 0) emptyList() else listOf(Word(" "))) + start + Word(".")
    }
}

/** What is said of a road that works, of one that is down and holds its traffic, and of one that lets it go outside meanwhile. */
private fun by(road: Road, works: Int, waits: Int, around: Int): Int = if (road.state != Road.State.DOWN) works else if (road.waits) waits else around

private fun names(r: Resources, road: Road): List<Word> {
    val all = road.apps.map { Word(it.name, road) } + road.sites.map { Word(it, road) }
    // "and 1 more" would be longer than the name itself
    val shown = if (all.size <= NAMES + 1) all else all.take(NAMES)
    val more = all.size - shown.size
    return join(r, shown.map { listOf(it) } + if (more > 0) listOf(listOf(Word(r.getString(R.string.mk_say_more, more), road))) else emptyList())
}

/** "a", "a and b", "a, b and c" */
private fun join(r: Resources, parts: List<List<Word>>): List<Word> = parts.flatMapIndexed { i, part ->
    val before = when (i) {
        0 -> null
        parts.lastIndex -> r.getString(R.string.mk_say_and)
        else -> ", "
    }
    listOfNotNull(before?.let { Word(it) }) + part
}

/** Puts the words where the text has %1$s and %2$s, in the order of the language. */
private fun fill(text: String, vararg words: List<Word>): List<Word> {
    val out = mutableListOf<Word>()
    var at = 0
    Regex("""%(\d)\${'$'}s""").findAll(text).forEach { m ->
        if (m.range.first > at) out += Word(text.substring(at, m.range.first))
        out += words[m.groupValues[1].toInt() - 1]
        at = m.range.last + 1
    }
    if (at < text.length) out += Word(text.substring(at))
    return out
}
