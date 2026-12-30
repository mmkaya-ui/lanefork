/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.celzero.bravedns.service.WhyBlocked.AppItems
import com.celzero.bravedns.service.WhyBlocked.Cause
import com.celzero.bravedns.service.WhyBlocked.Item
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Finds which of [suspects] an app cannot do without. Everything is let through first, then half
 * of it, and so on; each time someone says whether the app works. One cause among 30 takes seven
 * answers at most. When the app needs several of them, it goes on until all are found.
 */
data class CulpritSearch(
    val suspects: List<String>,
    /** found so far */
    val needed: List<String> = emptyList(),
    val step: Step = Step.ALL,
    // together with those found, the first [works] are enough and the first [fails] are not
    private val works: Int = suspects.size,
    private val fails: Int = 0
) {
    enum class Step { ALL, PART, FOUND_ONLY, DONE, NOT_US }

    /** What has to be let through for the next answer; the rest is held back. */
    val through: List<String>
        get() = when (step) {
            Step.ALL -> suspects
            Step.PART -> needed + suspects.take((works + fails) / 2)
            Step.FOUND_ONLY, Step.DONE -> needed
            Step.NOT_US -> emptyList()
        }

    val isOver: Boolean get() = step == Step.DONE || step == Step.NOT_US

    /** How many more answers it takes when the app needs only one thing more. */
    val questionsLeft: Int
        get() = when (step) {
            Step.ALL -> 1 + halvings(suspects.size) + (if (suspects.size > 1) 1 else 0)
            Step.PART -> halvings(works - fails) + 1
            Step.FOUND_ONLY -> 1
            Step.DONE, Step.NOT_US -> 0
        }

    private fun halvings(n: Int) = if (n <= 1) 0 else Int.SIZE_BITS - (n - 1).countLeadingZeroBits()

    fun answer(itWorks: Boolean): CulpritSearch = when (step) {
        Step.ALL -> if (itWorks) narrow(suspects.size, 0) else copy(step = Step.NOT_US)
        Step.PART -> ((works + fails) / 2).let { if (itWorks) narrow(it, fails) else narrow(works, it) }
        Step.FOUND_ONLY -> if (itWorks) copy(step = Step.DONE) else narrow(suspects.size, 0)
        Step.DONE, Step.NOT_US -> this
    }

    private fun narrow(works: Int, fails: Int): CulpritSearch {
        if (works - fails > 1) return copy(step = Step.PART, works = works, fails = fails)
        // the last of those that are enough is one it needs; what came after it is not
        val left = suspects.take(works - 1)
        return CulpritSearch(left, needed + suspects[works - 1], if (left.isEmpty()) Step.DONE else Step.FOUND_ONLY)
    }

    /** An app that gets further may ask for things it did not ask for before. */
    fun with(more: List<String>): CulpritSearch = CulpritSearch((suspects + more).distinct())
}

/**
 * The search that is going on. It outlives the screen, as one has to leave it to try the app. What
 * it lets through ends by itself after [TIME_MS], also when nobody comes back.
 */
object Culprit {
    enum class Note { NONE, ASKED_MORE, TOO_LATE }

    data class Running(val app: AppItems, val search: CulpritSearch, val until: Long, val note: Note = Note.NONE)

    const val TIME_MS = 30 * 60 * 1000L

    var running by mutableStateOf<Running?>(null)
        private set

    /** Names that are held back now and can be let through one by one. */
    fun suspects(app: AppItems): List<String> {
        val timed = TimedRules.current().filter { it.uid == app.uid }.map { it.domain }.toSet()
        return app.items.filter { canTry(it) && it.target !in timed }.map { it.target }.distinct()
    }

    private fun canTry(item: Item) = item.isName && item.cause in setOf(Cause.LIST, Cause.SERVER, Cause.RULE)

    suspend fun start(app: AppItems) {
        stop()
        val suspects = withContext(Dispatchers.IO) { suspects(app) }
        if (suspects.isNotEmpty()) go(app, CulpritSearch(suspects), emptyList())
    }

    /** [seen]: what the app was refused lately, to find out whether it asked for more. */
    suspend fun answer(itWorks: Boolean, now: Long = System.currentTimeMillis(), seen: suspend () -> List<AppItems>) {
        val r = running ?: return
        val had = r.search.through
        // it was held back again before the app was tried, or nobody knows
        if (now > r.until && !r.search.isOver) return go(r.app, r.search, had, Note.TOO_LATE)
        if (r.search.step == CulpritSearch.Step.ALL && !itWorks) {
            val more = seen().filter { it.uid == r.app.uid }.flatMap { it.items }.filter(::canTry).map { it.target } - had.toSet()
            if (more.isNotEmpty()) return go(r.app, r.search.with(more), had, Note.ASKED_MORE)
        }
        go(r.app, r.search.answer(itWorks), had)
    }

    private suspend fun go(app: AppItems, next: CulpritSearch, had: List<String>, note: Note = Note.NONE) {
        TimedRules.swap(app.uid, had, next.through, TIME_MS)
        running = Running(app, next, System.currentTimeMillis() + TIME_MS, note)
    }

    /** Lets what was found through for good. */
    suspend fun keep() {
        val r = running ?: return
        stop()
        withContext(Dispatchers.IO) {
            r.search.needed.forEach { DomainRulesManager.changeStatus(it, r.app.uid, "", DomainRulesManager.DomainType.DOMAIN, DomainRulesManager.Status.TRUST) }
        }
        VpnController.closeConnectionsIfNeeded(r.app.uid, "allowed")
    }

    /** Everything is as it was before the search. */
    suspend fun stop() {
        val r = running ?: return
        TimedRules.swap(r.app.uid, r.search.through, emptyList(), TIME_MS)
        running = null
    }
}
