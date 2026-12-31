/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.about

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.celzero.bravedns.util.Themes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The About page has to show under which licences the app and its parts really are. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w400dp-h700dp-mdpi")
class LicencesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val files get() = LicenceFiles.all(compose.activity)

    private fun open() {
        compose.activity.setTheme(Themes.getTheme(Themes.LIGHT.id))
        compose.runOnUiThread { showLicences(compose.activity) }
        compose.waitForIdle()
    }

    @Test fun `Lanefork's own licence comes first, and no file is left out`() {
        assertEquals(listOf("LICENSE.txt", "NOTICE.txt", "LIBRARIES.txt"), files.take(3))
        assertEquals(File("src/main/assets/licenses").list()!!.toSet(), files.toSet())
        assertEquals(files.size, files.toSet().size)
    }

    @Test fun `every licence can be opened and read to its end`() {
        open()
        for (file in files) {
            compose.onNodeWithTag("licence.$file").performScrollTo().performClick()
            compose.waitForIdle()
            val last = LicenceFiles.paragraphs(compose.activity, file).last()
            compose.onNodeWithTag("licence.text").performScrollToNode(hasText(last))
            compose.onNodeWithText(last).assertIsDisplayed()
            compose.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss() }
            compose.waitForIdle()
        }
    }

    @Test fun `no word of a licence is lost when its lines are joined`() {
        val space = Regex("\\s+")
        for (file in files) {
            val text = File("src/main/assets/licenses/$file").readText()
            val words = text.lines().filterNot { Regex("[\\s=-]{10,}").matches(it) }.joinToString(" ").trim().split(space)
            assertEquals(file, words, LicenceFiles.paragraphs(text).joinToString(" ").split(space))
        }
    }

    @Test fun `a sentence goes on, a list and an address start a line of their own`() {
        val text = "This sentence is so long that the file breaks it at the end\r\nof a line.\r\n\r\n====================\r\nTwo things that you may do with a file that is this wide:\n" +
            "  a) read it\n  b) keep it\nA library with a rather long name, and the makers behind it\n  https://example.org/a-library-with-a-rather-long-name-as-well\nAnother library\n"
        assertEquals(
            listOf("This sentence is so long that the file breaks it at the end of a line.",
                "Two things that you may do with a file that is this wide:\na) read it\nb) keep it\n" +
                    "A library with a rather long name, and the makers behind it\nhttps://example.org/a-library-with-a-rather-long-name-as-well\nAnother library"),
            LicenceFiles.paragraphs(text))
    }

    @Test fun `the list names what the app is built with`() {
        val list = LicenceFiles.paragraphs(compose.activity, "LIBRARIES.txt").joinToString("\n")
        for (name in listOf("Koin", "Guava", "gvisor.dev/gvisor", "github.com/miekg/dns", "desugar_jdk_libs")) assertTrue(name, name in list)
    }
}
