/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.database.SeenWay
import com.celzero.bravedns.service.PlainWords.Order
import com.celzero.bravedns.service.PlainWords.Verb
import com.celzero.bravedns.service.PlainWords.What
import com.celzero.bravedns.service.Preview.Effect
import com.celzero.bravedns.ui.compose.simple.Samples
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewTest {
    private val tv = Samples.tv
    private val bank = Samples.bank
    private val video = What.Site(listOf("video.com"), "video.com")
    private val passed = listOf(
        SeenWay("video.com", tv.uid, "wg1", 5),
        SeenWay("cdn.video.com", 4711, "", 2),
        SeenWay("notvideo.com", tv.uid, "wg1", 100),
        SeenWay("a.example.com,img.video.com", tv.uid, "wg2", 1)
    )
    private val held = listOf(SeenWay("ads.video.com", tv.uid, "", 9), SeenWay("other.com", tv.uid, "", 3))

    private fun count(verb: Verb, what: What, road: String? = null) = Preview.count(Order(verb, what, road), Samples.map, passed, held)

    @Test
    fun `blocking a website counts everything below it and nothing that only sounds alike`() {
        assertEquals(Effect(8, 2), count(Verb.BLOCK, video))
        assertEquals(Effect(0, 0), count(Verb.BLOCK, What.Site(listOf("com.video"), "")))
    }

    @Test
    fun `allowing counts what was blocked`() {
        assertEquals(Effect(9, 1), count(Verb.ALLOW, video))
        assertEquals(Effect(12, 1), count(Verb.ALLOW, What.App(tv)))
    }

    @Test
    fun `what already goes that way is not moved`() {
        assertEquals(Effect(3, 2), count(Verb.SEND, video, "wg1"))
        assertEquals(Effect(6, 1), count(Verb.SEND, video, Roads.OUTSIDE))
        // "with everything else" is Sweden here
        assertEquals(Effect(1, 1), count(Verb.SEND, What.App(tv), null))
    }

    @Test
    fun `an app that left no trace is not called idle`() {
        assertNull(count(Verb.BLOCK, What.App(bank)))
    }
}
