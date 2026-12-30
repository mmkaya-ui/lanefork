/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.R
import com.celzero.bravedns.backup.BackupCrypt
import com.celzero.bravedns.ui.compose.networksettings.NetworkAlertDialogBuilder
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Asks for the password of a backup file and hands it to the worker, see [BackupCrypt]. */
object BackupPassword {
    /** For a new backup. False when it is to have none. */
    suspend fun choose(context: Context): Boolean {
        while (true) {
            val first = ask(context, R.string.mk_backup_lock_title, R.string.mk_backup_lock_about, R.string.mk_backup_lock_yes, R.string.mk_backup_lock_no)
            val password = first?.takeIf { it.isNotEmpty() }
            if (first == null) {
                BackupCrypt.hand(null)
                return false
            }
            // a slip of the finger would lock its owner out for good
            if (password == null || ask(context, R.string.mk_backup_lock_repeat, null, R.string.mk_backup_lock_yes, R.string.lbl_cancel) != password) continue
            BackupCrypt.hand(password.toCharArray())
            return true
        }
    }

    /** For a backup that is to be restored. False when it has a password that nobody could tell. */
    suspend fun unlock(context: Context, uri: Uri?, path: String?): Boolean {
        fun open(): InputStream? = if (path != null) FileInputStream(File(path)) else uri?.let { context.contentResolver.openInputStream(it) }
        BackupCrypt.hand(null)
        val locked = withContext(Dispatchers.IO) {
            try {
                open()?.use { BackupCrypt.isLocked(it) } == true
            } catch (_: Exception) {
                false // the worker says what is wrong with the file
            }
        }
        if (!locked) return true
        var about = R.string.mk_backup_open_about
        while (true) {
            val password = ask(context, R.string.mk_backup_open_title, about, R.string.mk_backup_open_yes, R.string.lbl_cancel) ?: return false
            val chars = password.toCharArray()
            val right = password.isNotEmpty() && withContext(Dispatchers.IO) {
                try {
                    open()?.use { BackupCrypt.opens(it, chars) } == true
                } catch (_: Exception) {
                    false // also when Android took back the right to read it
                }
            }
            if (right) {
                BackupCrypt.hand(chars)
                return true
            }
            about = R.string.mk_backup_open_wrong
        }
    }

    private suspend fun ask(context: Context, title: Int, about: Int?, yes: Int, no: Int): String? = suspendCancellableCoroutine { wait ->
        var text by mutableStateOf("")
        val builder = NetworkAlertDialogBuilder(context, R.style.App_Dialog_NoDim).setTitle(title)
        if (about != null) builder.setMessage(about)
        val dialog = builder
            .setContent {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).testTag("backup_password"),
                    label = { Text(stringResource(R.string.mk_backup_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
                )
            }
            .setPositiveButton(yes) { _, _ -> if (wait.isActive) wait.resume(text) }
            .setNegativeButton(no) { _, _ -> if (wait.isActive) wait.resume(null) }
            .setCancelable(false)
            .create()
        wait.invokeOnCancellation { dialog.window?.decorView?.post { dialog.dismiss() } }
        dialog.show()
    }
}
