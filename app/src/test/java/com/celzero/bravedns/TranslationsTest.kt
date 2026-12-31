/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The languages Lanefork offers in full: no text on a screen may fall back to English or lose a value. */
class TranslationsTest {
    private val full = listOf("tr", "de", "fr", "es", "pt", "pt-rBR")
    private val value = Regex("%(\\d+\\$)?[-+0,.]*\\d*[sdf]")

    private fun texts(folder: File): Map<String, List<String>> =
        folder.listFiles { f -> f.name.startsWith("strings") && f.name.endsWith(".xml") }.orEmpty().flatMap { file ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }
                .filter { it.getAttribute("translatable") != "false" }
                .map { e ->
                    val items = e.getElementsByTagName("item")
                    e.getAttribute("name") to if (items.length == 0) listOf(e.textContent) else (0 until items.length).map { items.item(it).textContent }
                }
        }.toMap()

    /** the names of all texts that code or another resource uses */
    private val used: Set<String> by lazy {
        val name = Regex("R\\.(?:string|plurals|array)\\.(\\w+)|@(?:string|array)/(\\w+)")
        File("src").walk()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java" || it.extension == "xml") }
            .filter { "test" !in it.invariantSeparatorsPath.split('/')[1].lowercase() }
            .flatMap { f -> name.findAll(f.readText()).map { it.groupValues[1] + it.groupValues[2] } }.toSet()
    }

    private fun check(edition: String) {
        val english = texts(File("src/$edition/res/values"))
        assertTrue("$edition: ${english.size}", english.isNotEmpty())
        val wrong = mutableListOf<String>()
        for (language in full) {
            val own = texts(File("src/$edition/res/values-$language"))
            for ((name, source) in english) {
                val text = own[name]
                val onlyValues = source.none { s -> value.replace(s, "").any { it.isLetter() } } // the same in every language
                if (text == null) { if (name in used && !onlyValues) wrong += "$language $name is missing"; continue }
                val expected = value.findAll(source.last()).map { it.value }.sorted().toList()
                val found = value.findAll(text.last()).map { it.value }.sorted().toList()
                if (expected != found) wrong += "$language $name has $found instead of $expected"
                if (text.any { it.isBlank() } && source.none { it.isBlank() }) wrong += "$language $name is empty"
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test fun `every text is there with the same values`() = check("main")

    @Test fun `the texts of the Google Play edition are there too`() = check("play")

    @Test fun `the About screen says who made Lanefork and whose authors it lists`() {
        for (folder in listOf("values") + full.map { "values-$it" }) {
            val own = texts(File("src/main/res/$folder"))
            assertTrue(folder, "mmkaya-ui." in own.getValue("about_multi_credits").single())
            assertTrue(folder, "Rethink" in own.getValue("about_rethink_authors").single())
        }
    }

    @Test fun `no language says that Lanefork is under the licence of Rethink`() {
        val folders = File("src/main/res").listFiles { f -> f.name.startsWith("values") }!!
        val lines = folders.associate { it.name to texts(it)["about_license"].orEmpty() }.filterValues { it.isNotEmpty() }
        assertEquals((listOf("values") + full.map { "values-$it" }).toSet(), lines.keys)
        lines.forEach { (folder, text) -> assertTrue(folder, text.none { "Apache" in it }) }
    }
}
