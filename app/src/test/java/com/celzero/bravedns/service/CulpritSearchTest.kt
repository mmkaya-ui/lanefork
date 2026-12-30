/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.service.CulpritSearch.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CulpritSearchTest {
    private fun names(n: Int) = (1..n).map { "site$it.example" }

    /** Answers like an app that works once it gets all of [needs]; the search and the number of answers. */
    private fun run(suspects: List<String>, needs: Set<String>): Pair<CulpritSearch, Int> {
        var s = CulpritSearch(suspects)
        var answers = 0
        while (!s.isOver) {
            assertTrue("$suspects $needs", answers < 200)
            s = s.answer(s.through.containsAll(needs))
            answers++
        }
        return s to answers
    }

    @Test
    fun `one cause among any number is found within the promised number of answers`() {
        for (n in 1..64) for (cause in names(n)) {
            val (s, answers) = run(names(n), setOf(cause))
            assertEquals(listOf(cause), s.needed)
            assertTrue("$n: $answers", answers <= CulpritSearch(names(n)).questionsLeft)
        }
        assertEquals(7, CulpritSearch(names(30)).questionsLeft)
    }

    @Test
    fun `several causes are all found, and nothing else`() {
        repeat(3000) { seed ->
            val r = Random(seed)
            val all = names(1 + r.nextInt(40))
            val needs = all.shuffled(r).take(1 + r.nextInt(minOf(4, all.size))).toSet()
            assertEquals("run $seed", needs, run(all, needs).first.needed.toSet())
        }
    }

    @Test
    fun `an app that stays broken with everything let through has another problem`() {
        val s = CulpritSearch(names(5)).answer(false)
        assertEquals(Step.NOT_US, s.step)
        assertTrue(s.isOver && s.through.isEmpty() && s.needed.isEmpty())
    }

    @Test
    fun `what the app asks for later is searched too`() {
        val s = CulpritSearch(names(2)).with(listOf("late.example", "site1.example"))
        assertEquals(listOf("site1.example", "site2.example", "late.example"), s.through)
        assertEquals(listOf("late.example"), run(s.suspects, setOf("late.example")).first.needed)
    }

    @Test
    fun `random answers always come to an end`() {
        repeat(2000) { seed ->
            val r = Random(seed)
            var s = CulpritSearch(names(1 + r.nextInt(30)))
            repeat(400) { if (!s.isOver) s = s.answer(r.nextBoolean()) }
            assertTrue("run $seed", s.isOver)
            assertFalse(s.needed.size != s.needed.toSet().size)
        }
    }
}
