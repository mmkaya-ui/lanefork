/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.about

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.simple.Chevron
import com.celzero.bravedns.ui.compose.simple.MenuRow

/** The licence texts that the app carries: Lanefork's own, and those of everything in it that others made. */
internal object LicenceFiles {
    private const val FOLDER = "licenses"
    private const val OWN = "LICENSE.txt"
    private const val OTHERS = "NOTICE.txt"
    private const val LIBRARIES = "LIBRARIES.txt"
    private val first = listOf(OWN, OTHERS, LIBRARIES)

    private val blank = Regex("\\n[ \\t]*\\n")
    private val rule = Regex("[\\s=-]{10,}")
    private val item = Regex("""^\s*(\(?[a-zA-Z0-9]{1,2}[.)]|[-*•])\s.*""")

    fun all(context: Context): List<String> {
        val there = context.assets.list(FOLDER).orEmpty().toList()
        return first.filter { it in there } + (there - first.toSet()).sorted()
    }

    fun title(context: Context, file: String): String = when (file) {
        OWN -> context.getString(R.string.licences_own)
        OTHERS -> context.getString(R.string.licences_others)
        LIBRARIES -> context.getString(R.string.licences_libraries)
        else -> file.removeSuffix(".txt")
    }

    fun paragraphs(context: Context, file: String): List<String> =
        paragraphs(context.assets.open("$FOLDER/$file").bufferedReader().use { it.readText() })

    /** The files are broken into lines for a wide screen. Here a line goes on where the text does, and a phone breaks it itself. */
    fun paragraphs(text: String): List<String> =
        text.replace("\r\n", "\n").split(blank).map { block ->
            var before = 0
            block.lines().filterNot { it.isBlank() || rule.matches(it) }.fold(StringBuilder()) { out, line ->
                val words = line.trim()
                val address = words.substringBefore(' ').let { '/' in it && '.' in it }
                if (out.isNotEmpty()) out.append(if (before < WRAPPED || address || item.matches(line)) '\n' else ' ')
                before = if (address && ' ' !in words) 0 else words.length // nothing goes on after an address
                out.append(words)
            }.toString()
        }.filter { it.isNotEmpty() }

    private const val WRAPPED = 55
}

@Composable
internal fun LicencesContent(files: List<Pair<String, String>>, open: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        files.forEach { (file, title) ->
            MenuRow(title, null, null, Modifier.testTag("licence.$file"), help = false, end = { Chevron() }, onClick = { open(file) })
        }
    }
}

@Composable
internal fun LicenceTextContent(paragraphs: List<String>) {
    SelectionContainer {
        LazyColumn(Modifier.fillMaxWidth().testTag("licence.text"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

fun showLicences(context: Context) {
    val files = LicenceFiles.all(context).map { it to LicenceFiles.title(context, it) }
    AboutDialogBuilder(context)
        .setTitle(R.string.licences_title)
        .setContent { LicencesContent(files) { showLicence(context, it) } }
        .setCloseButton()
        .show()
}

private fun showLicence(context: Context, file: String) {
    val text = LicenceFiles.paragraphs(context, file)
    AboutDialogBuilder(context)
        .setTitle(LicenceFiles.title(context, file))
        .setContent { LicenceTextContent(text) }
        .setCloseButton()
        .show()
}
