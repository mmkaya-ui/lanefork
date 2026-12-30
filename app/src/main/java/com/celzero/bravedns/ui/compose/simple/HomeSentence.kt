/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.content.res.Resources
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Road
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.ui.compose.lines.Moving
import com.celzero.bravedns.ui.compose.lines.lineColor
import com.celzero.bravedns.ui.compose.themeColor

/** A piece of the sentence. [road] gives a word its colour; [moves] is what a tap can send elsewhere, null opens the map. */
internal data class Word(val text: String, val road: Road? = null, val moves: Moving? = null)

/** Names per road before the rest is only counted. */
private const val NAMES = 2

/** Where everything goes, as one sentence: what most things do comes first, then what differs. */
internal fun sentenceOf(r: Resources, map: RoadMap): List<Word> {
    val rest = map.roads.firstOrNull { it.takesRest } ?: map.outside ?: return emptyList()
    val special = map.roads.filter { it.id != rest.id && (it.id == Roads.OUTSIDE || it.state != Road.State.OFF) && (it.apps.isNotEmpty() || it.sites.isNotEmpty()) }.sortedBy { it.id == Roads.OUTSIDE }
    val said = mutableListOf<List<Word>>()
    if (rest.id != Roads.OUTSIDE) said += fill(r.getString(by(rest, R.string.mk_say_all, R.string.mk_say_all_waits, R.string.mk_say_all_around)), listOf(Word(rest.name, rest, Moving.Rest(rest.id))))
    special.forEach { road ->
        val n = road.apps.size + road.sites.size
        val who = names(r, road)
        said += if (road.id == Roads.OUTSIDE) fill(r.getQuantityString(R.plurals.mk_say_outside, n), who)
        else fill(r.getQuantityString(by(road, R.plurals.mk_say_some, R.plurals.mk_say_some_wait, R.plurals.mk_say_some_around), n), who, listOf(Word(road.name, road)))
    }
    if (rest.id == Roads.OUTSIDE) {
        val direct = listOf(Word(r.getString(R.string.mk_say_straight), rest, Moving.Rest(rest.id).takeIf { map.vpns.isNotEmpty() }))
        said += fill(r.getString(if (said.isEmpty()) R.string.mk_say_all_out else R.string.mk_say_rest_out), direct)
    }
    if (special.all { it.apps.size + it.sites.size == 1 }) return join(r, said) + Word(".")
    // several names in a row, each with commas of their own, are easier to read as short sentences
    return said.flatMapIndexed { i, part ->
        val first = part.first()
        val start = if (first.road == null) listOf(first.copy(text = first.text.replaceFirstChar { it.titlecase(r.configuration.locales[0]) })) + part.drop(1) else part
        (if (i == 0) emptyList() else listOf(Word(" "))) + start + Word(".")
    }
}

/** What is said of a road that works, of one that is down and holds its traffic, and of one that lets it go outside meanwhile. */
private fun by(road: Road, works: Int, waits: Int, around: Int): Int = if (road.state != Road.State.DOWN) works else if (road.waits) waits else around

private fun names(r: Resources, road: Road): List<Word> {
    val all = road.apps.map { Word(it.name, road, Moving.App(it, road.id)) } + road.sites.map { Word(it, road, Moving.Site(it, road.id)) }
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

/** The sentence on the home screen. A tap on a coloured word opens what it can be changed to. */
@Composable
internal fun HomeSentence(map: RoadMap, onMove: (Moving) -> Unit, onMap: () -> Unit, modifier: Modifier = Modifier) {
    val words = sentenceOf(LocalResources.current, map)
    val colors = map.roads.associate { it.id to if (it.state == Road.State.DOWN) themeColor(R.attr.accentBad) else lineColor(it.id) }
    Text(text(words, colors, onMove, onMap), modifier.testTag("sentence"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
}

private fun text(words: List<Word>, colors: Map<String, Color>, onMove: (Moving) -> Unit, onMap: () -> Unit): AnnotatedString = buildAnnotatedString {
    words.forEach { w ->
        if (w.road == null) append(w.text)
        else withLink(LinkAnnotation.Clickable(w.text, TextLinkStyles(SpanStyle(colors[w.road.id] ?: Color.Unspecified, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))) {
            if (w.moves != null) onMove(w.moves) else onMap()
        }) { append(w.text) }
    }
}
