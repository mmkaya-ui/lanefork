/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.DomainHash
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// org.json is only a stub outside Robolectric
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class BlocklistsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun parse(vararg lines: String) = BlocklistParser().apply { lines.forEach(::add) }.build()

    private fun hashes(vararg names: String) = LongArray(names.size) { DomainHash.of(names[it]) }

    @Test
    fun `hash is the one of the script that builds the ranking`() {
        assertEquals(DOUBLECLICK, DomainHash.of("doubleclick.net"))
        assertEquals(DOUBLECLICK, DomainHash.of("DoubleClick.net"))
        assertEquals(EXAMPLE_EXACT, DomainHash.of("a.b.example.com", exact = true))
    }

    @Test
    fun `shipped ranking knows the usual trackers and no everyday site`() {
        val ranked = File("src/main/assets/blocklists/popular.bin").readBytes()
        val b = java.nio.ByteBuffer.wrap(ranked).asLongBuffer()
        val set = DomainSet.of(LongArray(b.remaining()) { b.get(it) })
        listOf("doubleclick.net", "googletagmanager.com", "app-measurement.com").forEach { assertTrue(it, set.blocks(it)) }
        listOf("google.com", "github.com", "wikipedia.org").forEach { assertFalse(it, set.blocks(it)) }
    }

    @Test
    fun `an entry blocks what is below it and nothing that only ends alike`() {
        val set = parse("||ads.example.com^")
        assertTrue(set.blocks("ads.example.com"))
        assertTrue(set.blocks("x.y.ADS.example.com."))
        assertFalse(set.blocks("example.com"))
        assertFalse(set.blocks("bads.example.com"))
        assertFalse(set.blocks("com"))
        assertFalse(set.blocks(""))
        assertFalse(set.blocks("."))
    }

    @Test
    fun `all usual formats are read`() {
        val set = parse(
            "# comment", "! comment", "[Adblock Plus]", "", "  plain.example  # why", "*.wild.example",
            "0.0.0.0 host.example other.example", "127.0.0.1\ttab.example", "||rule.example^", "||strong.example^\$important"
        )
        listOf("plain", "sub.plain", "wild", "host", "other", "tab", "rule", "strong").forEach {
            assertTrue(it, set.blocks("$it.example"))
        }
        // a hosts file names each host by itself
        assertFalse(set.blocks("sub.host.example"))
        assertEquals(7, set.size)
    }

    @Test
    fun `lines that are no whole name are left out`() {
        val set = parse(
            "0.0.0.0 localhost", "0.0.0.0 0.0.0.0", "com", "||com^", "||ads.example^\$client=kids", "||example.com/ads", "||ad*.example^",
            "example.com##.banner", "192.168.1.1", "<html>", "1.2.3.4 redirected.example", "/regex.example/"
        )
        assertEquals(0, set.size)
    }

    @Test
    fun `exceptions of a list win over its entries`() {
        val set = parse("||example.com^", "@@||good.example.com^")
        assertTrue(set.blocks("bad.example.com"))
        assertFalse(set.blocks("good.example.com"))
        assertFalse(set.blocks("very.good.example.com"))
    }

    @Test
    fun `international names are stored the way they are looked up`() {
        assertTrue(parse("||münchen.example^").blocks("xn--mnchen-3ya.example"))
    }

    @Test
    fun `file holds the same names and damaged ones are refused`() {
        org.junit.Assume.assumeTrue("Windows locks a file that is mapped, Android does not", File.separatorChar == '/')
        val file = folder.newFile("list")
        val set = parse("||a.example^", "0.0.0.0 b.example", "@@||c.a.example^")
        DomainSet.write(set, file)

        val read = DomainSet.open(file)!!
        assertArrayEquals(set.blockedHashes(), read.blockedHashes())
        assertArrayEquals(set.allowedHashes(), read.allowedHashes())

        file.writeBytes(file.readBytes().dropLast(3).toByteArray())
        assertNull(DomainSet.open(file))
        file.writeText("<html>sign in to our Wi-Fi</html>")
        assertNull(DomainSet.open(file))
        file.writeText("")
        assertNull(DomainSet.open(file))
    }

    @Test
    fun `optimized list keeps the best fifth, what was seen, and all exceptions`() {
        val full = parse(*(1..100).map { "||n$it.example^" }.toTypedArray(), "@@||good.n1.example^")
        val ranked = hashes("other.example", *(1..60).map { "n$it.example" }.toTypedArray())
        val cut = Blocklists.cut(full, ranked, hashes("n99.example", "elsewhere.example"))

        assertEquals(21, cut.size)
        assertTrue(cut.blocks("n20.example"))
        assertFalse(cut.blocks("n21.example"))
        assertTrue(cut.blocks("n99.example"))
        assertFalse(cut.blocks("good.n1.example"))
        assertFalse(cut.blocks("other.example"))
    }

    @Test
    fun `learns the entry that the optimized list missed, not the name`() {
        val full = parse("||a.example^", "||b.example^", "@@||fine.b.example^")
        val cut = DomainSet.of(hashes("a.example"), full.allowedHashes())
        val missed = Blocklists.missed(listOf("x.a.example", "deep.b.example", "fine.b.example", "c.example"), full, cut)
        assertEquals(hashes("b.example").toSet(), missed)
    }

    @Test
    fun `choices survive saving, and unknown or dangerous ones are dropped`() {
        // the edition for Google Play takes no lists of one's own, see PlayEditionTest
        org.junit.Assume.assumeTrue(com.celzero.bravedns.BuildConfig.AD_BLOCKING)
        val own = Blocklists.Choice("own_1f", name = "Mine", url = "https://example.com/list.txt")
        val chosen = listOf(Blocklists.Choice(BlocklistCatalog.RECOMMENDED, optimized = true), own)
        assertEquals(chosen, Blocklists.read(Blocklists.write(chosen)))

        val bad = listOf(
            Blocklists.Choice("gone"),
            own.copy(id = "../../databases/x"),
            own.copy(url = "http://example.com/list.txt"),
            own.copy(url = "file:///data/x")
        )
        assertEquals(emptyList<Blocklists.Choice>(), Blocklists.read(Blocklists.write(bad)))
        assertEquals(emptyList<Blocklists.Choice>(), Blocklists.read("not json"))
    }

    @Test
    fun `several lists add up and are named in the log`() {
        Blocklists.useForTest("Big Optimized:Ads" to parse("||a.example^"), "Bad:Security" to parse("||a.example^", "||b.example^"))
        assertEquals("Big Optimized:Ads,Bad:Security", Blocklists.labelsFor("a.example"))
        assertEquals("Bad:Security", Blocklists.labelsFor("x.b.example"))
        assertEquals("", Blocklists.labelsFor("c.example"))
        assertTrue(Blocklists.blocks("b.example"))
        Blocklists.useForTest()
        assertFalse(Blocklists.blocks("b.example"))
    }

    @Test
    fun `catalog entries are complete and come straight from their makers`() {
        val all = BlocklistCatalog.all
        assertEquals(all.size, all.map { it.id }.toSet().size)
        all.forEach {
            assertTrue(it.url, Blocklists.isUsableUrl(it.url))
            assertFalse(it.url, it.url.contains("rethink"))
            assertTrue(it.id, it.maker != null && it.entries > 0 && Regex("[a-z0-9_]+").matches(it.id))
        }
        // only lists against ads have an optimized edition
        assertEquals(com.celzero.bravedns.BuildConfig.AD_BLOCKING, BlocklistCatalog.get(BlocklistCatalog.RECOMMENDED)!!.ranked)
    }

    private companion object {
        const val DOUBLECLICK = 2328206965629958095L
        const val EXAMPLE_EXACT = 8810156333996272110L
    }
}
