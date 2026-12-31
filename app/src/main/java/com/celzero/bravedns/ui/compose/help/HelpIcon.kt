/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.help

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.themeColor
import kotlinx.coroutines.launch
import java.util.Locale

@Volatile
private var byTitle: Pair<Locale, Map<String, Int>>? = null

/** The explanation for the setting that is shown as [title], if there is one. */
@StringRes
internal fun helpFor(resources: Resources, title: String): Int? {
    val locale = androidx.core.os.ConfigurationCompat.getLocales(resources.configuration)[0] ?: java.util.Locale.getDefault()
    val known = byTitle?.takeIf { it.first == locale }?.second
        // the first one wins where two settings have the same name
        ?: helpTexts.entries.reversed().associate { resources.getText(it.key).toString() to it.value }
            .also { byTitle = locale to it }
    return known[title]
}

/** A small question mark that explains [title] when tapped, or nothing if there is no explanation. */
@Composable
fun HelpIcon(title: String) {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    val help = remember(title, configuration) { helpFor(resources, title) } ?: return
    HelpIcon(title, help)
}

@Composable
fun HelpIcon(@StringRes titleRes: Int) {
    helpTexts[titleRes]?.let { HelpIcon(stringResource(titleRes), it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HelpIcon(title: String, @StringRes help: Int) {
    val tooltip = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            RichTooltip(
                title = { Text(title) },
                action = { TextButton({ tooltip.dismiss() }) { Text(stringResource(R.string.help_close)) } },
            ) { Text(stringResource(help)) }
        },
        state = tooltip,
    ) {
        // laid out small to keep the height of the row; touches count within 48 dp around it
        Box(
            Modifier.padding(horizontal = 8.dp).size(20.dp)
                .clickable(remember { MutableInteractionSource() }, ripple(bounded = false, radius = 18.dp), role = Role.Button) {
                    scope.launch { tooltip.show() }
                }
                .testTag("help"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_help), stringResource(R.string.help_about, title), Modifier.size(16.dp),
                tint = themeColor(R.attr.colorOnSurfaceVariant),
            )
        }
    }
}

/** Explains an icon or menu entry when it is held down, or hovered over with a mouse. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpOnHold(text: String?, content: @Composable () -> Unit) {
    if (text.isNullOrBlank()) return content()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(text) } },
        state = rememberTooltipState(),
        content = content,
    )
}
