/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.graphics.drawable.Drawable
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.animateFloatAsState
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.celzero.bravedns.R
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.ui.compose.themeColor
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A whole screen of our own: a large title that shrinks into the bar, and content that scrolls. */
@Composable
internal fun PlainScreen(@StringRes title: Int, messages: SnackbarHostState? = null, content: @Composable ColumnScope.() -> Unit) {
    val ground = MaterialTheme.colorScheme.background
    val scroll = rememberScrollState()
    val gone = with(LocalDensity.current) { 40.dp.toPx() }
    val shrunk by remember { derivedStateOf { scroll.value > gone } }
    val shown by animateFloatAsState(if (shrunk) 1f else 0f, Moves.color(), label = "title")
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val name = stringResource(title)
    Surface(Modifier.fillMaxSize(), color = ground, contentColor = themeColor(R.attr.primaryTextColor)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .heightIn(min = 56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (back != null) IconButton(back::onBackPressed, Modifier.testTag("back")) { Icon(LaneIcons.Back, stringResource(R.string.prov_back)) }
                // the large title below is the one that is read out
                Text(name, Modifier.weight(1f).padding(horizontal = 8.dp).alpha(shown).clearAndSetSemantics { },
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider(Modifier.alpha(shown), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Column(
                Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(name, Modifier.padding(bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                content()
            }
        }
        if (messages != null) Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) { SnackbarHost(messages) }
    }
}

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = themeColor(R.attr.primaryLightColorText), style = MaterialTheme.typography.bodyMedium)
}

/** One of several answers, of which exactly one holds. */
@Composable
internal fun Answer(tag: String, selected: Boolean, title: String, about: String? = null, lead: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected, null)
        Spacer(Modifier.width(12.dp))
        if (lead != null) { lead(); Spacer(Modifier.width(8.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (about != null) Quiet(about)
        }
    }
}

/** The picture of an app, or its first letter until that is there. */
@Composable
internal fun AppIcon(app: RoadApp, size: Dp = 28.dp) {
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, app.packageName) {
        value = withContext(Dispatchers.IO) { load(Utilities.getIcon(context, app.packageName, app.name)) }
    }
    val image = picture
    if (image != null) {
        Image(image, null, Modifier.size(size))
    } else {
        Box(Modifier.size(size).clip(CircleShape).background(themeColor(R.attr.chipColorBgNormal)), contentAlignment = Alignment.Center) {
            Text(app.name.take(1).uppercase(), style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun load(d: Drawable?): ImageBitmap? = runCatching { d?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()

/** Ticks apps in a list that can be searched. [onDone] gets the ids of those that are ticked. */
@Composable
internal fun AppPicker(title: String, apps: List<RoadApp>, ticked: Set<Int>, onDismiss: () -> Unit, onDone: (Set<Int>) -> Unit) {
    var chosen by remember(ticked) { mutableStateOf(ticked) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { AppList(apps, ticked, chosen) { chosen = it } },
        confirmButton = { TextButton({ onDone(chosen) }) { Text(stringResource(R.string.mk_done)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.lbl_cancel)) } }
    )
}

/** [first]: apps that are shown at the top. */
@Composable
internal fun AppList(apps: List<RoadApp>, first: Set<Int>, chosen: Set<Int>, onChange: (Set<Int>) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    // those that are on already stay at the top, but do not jump while the list is open
    val sorted = remember(apps, first) { apps.sortedByDescending { it.uid in first } }
    val shown = sorted.filter { it.name.contains(search.trim(), ignoreCase = true) }
    Column {
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().testTag("picker_search"), singleLine = true,
            label = { Text(stringResource(R.string.mk_search_apps)) })
        LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 8.dp)) {
            items(shown, key = { it.uid }) { app ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(app.uid in chosen, role = Role.Checkbox) { on -> onChange(if (on) chosen + app.uid else chosen - app.uid) }
                        .padding(vertical = 4.dp).testTag("picker_${app.uid}"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppIcon(app)
                    Text(app.name, Modifier.weight(1f))
                    Checkbox(app.uid in chosen, null)
                }
            }
        }
    }
}

/** Sends only what changed: those that were ticked to [road], the others back to the rest. */
internal fun sendChanges(had: Set<Int>, ticked: Set<Int>, road: String, move: (Set<Int>, String?) -> Unit) {
    if ((ticked - had).isNotEmpty()) move(ticked - had, road)
    if ((had - ticked).isNotEmpty()) move(had - ticked, null)
}

/** For names and addresses: on an ordinary keyboard "example.com" can become "example. com". */
internal val AddressKeyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)

/** What was typed, without the spaces that some keyboards put next to a dot all the same. */
internal fun joinedAtDots(typed: String): String = typed.replace(Regex("""\s*\.\s*"""), ".")

/** Asks for the name of a website. [onDone] says whether the text was one. */
@Composable
internal fun SiteDialog(onDismiss: () -> Unit, onDone: (String) -> Boolean) {
    var text by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mk_add_site)) },
        text = {
            OutlinedTextField(text, { text = it; wrong = false }, Modifier.fillMaxWidth().testTag("site_name"), singleLine = true, isError = wrong, keyboardOptions = AddressKeyboard,
                label = { Text(stringResource(R.string.mk_site_hint)) },
                supportingText = { Text(stringResource(if (wrong) R.string.mk_site_wrong else R.string.mk_site_about)) })
        },
        confirmButton = { TextButton({ if (onDone(joinedAtDots(text))) onDismiss() else wrong = true }, Modifier.testTag("site_done")) { Text(stringResource(R.string.mk_add)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.lbl_cancel)) } }
    )
}
