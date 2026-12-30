/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.ui.compose.simple.VpnExportContent
import com.celzero.bravedns.ui.compose.wireguard.qrCode
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The configuration of one VPN as a file or a QR code, for another device. It holds the private key. */
class VpnExportActivity : PlainActivity() {
    private val id by lazy { intent.getIntExtra(ID, -1) }
    private var name by mutableStateOf("")
    private var qr by mutableStateOf<Bitmap?>(null)

    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { to -> if (to != null) write(to) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) {
            val text = text() ?: return@LaunchedEffect finish()
            name = WireguardManager.getConfigName(id)
            qr = withContext(Dispatchers.Default) { qrCode(text) }
        }
        VpnExportContent(name, qr) { save.launch(fileName(name)) }
    }

    private suspend fun text(): String? = withContext(Dispatchers.IO) { WireguardManager.getConfigById(id)?.toWgQuickString() }

    private fun write(to: Uri) {
        lifecycleScope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    // "t": a longer file that is replaced must not keep its end
                    contentResolver.openOutputStream(to, "wt")!!.use { it.write(text()!!.toByteArray()) }
                }.isSuccess
            }
            Utilities.showToastUiCentered(this@VpnExportActivity, getString(if (done) R.string.mk_export_saved else R.string.mk_export_failed), Toast.LENGTH_LONG)
        }
    }

    companion object {
        private const val ID = "id"

        fun of(context: Context, id: Int): Intent = Intent(context, VpnExportActivity::class.java).putExtra(ID, id)

        /** WireGuard's own apps take the name of a VPN from its file: at most 15 of these characters. */
        internal fun fileName(name: String): String =
            name.replace(Regex("[^a-zA-Z0-9_=+.-]+"), "-").trim('-', '.').take(15).ifEmpty { "vpn" } + ".conf"
    }
}
