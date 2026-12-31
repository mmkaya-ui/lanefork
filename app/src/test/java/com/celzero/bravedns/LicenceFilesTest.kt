/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app has to carry the licences of everything that is in it. */
class LicenceFilesTest {
    private val inApp = File("src/main/assets/licenses")

    private fun File.lines() = readText().replace("\r\n", "\n")

    @Test
    fun `the app carries the same licence files as the repository`() {
        val here = File("../licenses").listFiles()!!.associate { it.name to it.lines() } +
            listOf("LICENSE", "NOTICE").associate { "$it.txt" to File("../$it").lines() }
        assertEquals(here.keys.sorted(), inApp.list()!!.sorted())
        here.forEach { (name, text) -> assertEquals(name, text, File(inApp, name).lines()) }
    }

    @Test
    fun `every file that NOTICE and the list name is there`() {
        val named = Regex("""licenses/([\w.-]+\.txt)""").findAll(File("../NOTICE").lines()).map { it.groupValues[1] } +
            Regex("""text is in ([\w.-]+\.txt)""").findAll(File(inApp, "LIBRARIES.txt").lines()).map { it.groupValues[1] }
        val names = named.toSet()
        assertTrue(names.toString(), names.size >= 5)
        assertEquals(emptyList<String>(), names.filterNot { File(inApp, it).isFile })
    }
}
