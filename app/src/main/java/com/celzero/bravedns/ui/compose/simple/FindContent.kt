/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.service.Culprit
import com.celzero.bravedns.service.CulpritSearch.Step
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.SiteNames

interface FindActions {
    fun answer(itWorks: Boolean)
    fun keepFound()
    fun stopFind()
}

/** One question at a time: does the app work now? */
@Composable
fun FindContent(r: Culprit.Running, act: FindActions) {
    val s = r.search
    val name = r.app.name.ifEmpty { stringResource(R.string.mk_some_app) }
    PlainCard(Modifier.testTag("find")) {
        Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            AppIcon(RoadApp(r.app.uid, r.app.packageName, name), 40.dp)
            Text(stringResource(R.string.mk_find_title, name), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        val say = when {
            r.note == Culprit.Note.TOO_LATE -> stringResource(R.string.mk_find_late)
            r.note == Culprit.Note.ASKED_MORE -> stringResource(R.string.mk_find_more, name)
            s.step == Step.ALL -> stringResource(R.string.mk_find_all, name)
            s.step == Step.PART -> stringResource(R.string.mk_find_part, s.through.size, s.suspects.size + s.needed.size, name)
            s.step == Step.FOUND_ONLY -> stringResource(R.string.mk_find_only, name)
            s.step == Step.DONE -> stringResource(R.string.mk_find_found, name)
            else -> stringResource(R.string.mk_find_not_us, name)
        }
        Text(say, Modifier.testTag("find_say").semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
        when (s.step) {
            Step.DONE -> {
                s.needed.forEach {
                    Text(it, Modifier.padding(top = 12.dp).testTag("found_$it"), style = MaterialTheme.typography.titleMedium)
                    SiteNames.ownerOf(it)?.let { owner -> Quiet(owner) }
                }
                Wide(R.string.mk_allow_always, "find_keep", true, act::keepFound)
                Wide(R.string.mk_find_keep, "find_stop", false, act::stopFind)
            }
            Step.NOT_US -> Wide(R.string.mk_find_done, "find_stop", true, act::stopFind)
            else -> {
                val left = s.questionsLeft
                // from everything down to one answer: it never jumps back
                LinearProgressIndicator({ 1f / (left + 1) }, Modifier.fillMaxWidth().padding(top = 16.dp))
                Quiet(pluralStringResource(R.plurals.mk_find_left, left, left), Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                    Button({ act.answer(true) }, Modifier.weight(1f).heightIn(min = 56.dp).testTag("find_works")) { Text(stringResource(R.string.mk_find_works)) }
                    FilledTonalButton({ act.answer(false) }, Modifier.weight(1f).heightIn(min = 56.dp).testTag("find_broken")) { Text(stringResource(R.string.mk_find_broken)) }
                }
                TextButton(act::stopFind, Modifier.fillMaxWidth().testTag("find_stop")) { Text(stringResource(R.string.mk_find_stop)) }
            }
        }
    }
}

@Composable
private fun Wide(text: Int, tag: String, main: Boolean, onClick: () -> Unit) {
    val m = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 56.dp).testTag(tag)
    if (main) Button(onClick, m) { Text(stringResource(text)) } else FilledTonalButton(onClick, m) { Text(stringResource(text)) }
}
