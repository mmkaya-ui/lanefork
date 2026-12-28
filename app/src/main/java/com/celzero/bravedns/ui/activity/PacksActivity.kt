/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.RulePacks
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.ui.compose.simple.PacksActions
import com.celzero.bravedns.ui.compose.simple.PacksContent
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import com.celzero.bravedns.ui.compose.wireguard.qrCode
import com.celzero.bravedns.util.Utilities
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch

/** Rules to give and to take, without any keys, see [RulePacks]. */
class PacksActivity : PlainActivity(), PacksActions {
    private var map by mutableStateOf<RoadMap?>(null)
    private var apps by mutableStateOf<List<RoadApp>>(emptyList())
    private var pack by mutableStateOf<RulePacks.Pack?>(null)
    private var applied by mutableStateOf<Set<RulePacks.Group>>(emptySet())

    private val scanner = registerForActivityResult(ScanContract()) { result -> result.contents?.let(::show) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(PACK)?.let(::show)
    }

    @Composable
    override fun Content() {
        WhileVisible {
            map = Roads.read()
            if (apps.isEmpty()) apps = Roads.apps()
        }
        val now = map ?: return
        val own = remember(now) { RulePacks.from(now, getString(R.string.mk_packs_mine)) }
        val picture = remember(own) {
            val text = RulePacks.write(own)
            if (own.isEmpty || text.toByteArray().size > RulePacks.MAX_QR) null else qrCode(text)?.asImageBitmap()
        }
        val banks = remember(apps) { apps.map { it.packageName }.filter(SimpleMode::dislikesVpns).takeIf { it.isNotEmpty() }?.let { RulePacks.Group(null, it, emptyList()) } }
        PacksContent(now, pack, banks, apps.associate { it.packageName to it.name }, picture, !own.isEmpty, applied, this)
    }

    private fun show(text: String) {
        pack = RulePacks.read(text)
        if (pack == null) Utilities.showToastUiCentered(this, getString(R.string.mk_packs_wrong), Toast.LENGTH_LONG)
    }

    override fun apply(group: RulePacks.Group, road: String) {
        lifecycleScope.launch {
            if (RulePacks.apply(group, road)) applied = applied + group else toastVpnFailed()
            map = Roads.read()
        }
    }

    override fun scan() = scanner.launch(ScanOptions().setOrientationLocked(false).setBeepEnabled(false).setPrompt(getString(R.string.mk_packs_scan)))

    override fun share() {
        val text = RulePacks.write(RulePacks.from(map ?: return, getString(R.string.mk_packs_mine)))
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    companion object {
        private const val PACK = "pack"

        fun forPack(context: Context, text: String): Intent = Intent(context, PacksActivity::class.java).putExtra(PACK, text)
    }
}
