/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R

/** [qr]: null while it is made, and for a configuration that is too long for one. */
@Composable
fun VpnExportContent(name: String, qr: Bitmap?, onSave: () -> Unit) {
    PlainScreen(R.string.mk_export_title) {
        Text(name, style = MaterialTheme.typography.titleLarge)
        PlainCard { Text(stringResource(R.string.mk_export_key)) }
        Quiet(stringResource(R.string.mk_export_one))
        if (qr != null) {
            Image(qr.asImageBitmap(), stringResource(R.string.mk_export_qr), Modifier.size(280.dp).align(Alignment.CenterHorizontally).testTag("export_qr"))
            Quiet(stringResource(R.string.mk_export_qr))
        }
        MainButton(stringResource(R.string.mk_export_save), modifier = Modifier.testTag("export_save"), onClick = onSave)
    }
}
