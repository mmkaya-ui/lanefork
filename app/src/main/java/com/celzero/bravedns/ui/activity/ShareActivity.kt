/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.activity

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.RulePacks
import com.celzero.bravedns.ui.compose.simple.ShareContent
import com.celzero.bravedns.ui.compose.simple.Shared
import com.celzero.bravedns.ui.compose.simple.WhileVisible
import com.celzero.bravedns.util.TunnelImporter
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * What another app shared: a page whose website gets a line, a WireGuard file, or a pack of
 * rules. Any app can open this screen, so it changes nothing before the user has tapped, and it
 * asks for the app lock first when there is one.
 */
class ShareActivity : PlainActivity() {
    private var map by mutableStateOf<RoadMap?>(null)
    private var unlocked by mutableStateOf(false)
    private var shared by mutableStateOf<Shared>(Shared.Nothing)
    private var done by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // no taps through a window that another app has put on top
        window.decorView.filterTouchesWhenObscured = true
        shared = read(intent)
        unlock()
    }

    @Composable
    override fun Content() {
        if (!unlocked) return
        WhileVisible { map = Roads.read() }
        map?.let { ShareContent(shared, it, done, ::chooseLine, ::addVpn, ::openPack, { startActivity(Intent(this, WgMainActivity::class.java)) }, ::finish) }
    }

    private fun read(intent: Intent): Shared {
        intent.getStringExtra(SITE)?.let { return Shared.Site(it) }
        if (intent.action != Intent.ACTION_SEND) return Shared.Nothing
        val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        return when {
            // a file:// address could name a file of this app itself
            file != null && file.scheme == "content" && !file.authority.orEmpty().startsWith(packageName) -> Shared.File(file)
            text.contains("[Interface]", ignoreCase = true) -> Shared.Config(text)
            RulePacks.read(text) != null -> Shared.Pack(text)
            else -> Roads.siteOf(text)?.let { Shared.Site(it) } ?: Shared.Nothing
        }
    }

    private fun chooseLine(site: String, road: String?) {
        lifecycleScope.launch {
            if (!Roads.moveSite(site, road)) return@launch toastVpnFailed()
            map = Roads.read()
            val name = map?.roads?.find { it.id == road }?.let { if (it.id == Roads.OUTSIDE) getString(R.string.mk_outside) else it.name }
            done = if (name == null) getString(R.string.mk_moved_rest, site) else getString(R.string.mk_moved, site, name)
        }
    }

    private fun addVpn(what: Shared) {
        when (what) {
            is Shared.Config -> lifecycleScope.launch {
                TunnelImporter.importTunnel(what.text) { message ->
                    lifecycleScope.launch(Dispatchers.Main) { Utilities.showToastUiCentered(this@ShareActivity, message.toString(), Toast.LENGTH_LONG) }
                }
                withContext(Dispatchers.Main) { openVpns(null) }
            }
            is Shared.File -> openVpns(what.uri)
            else -> Unit
        }
    }

    private fun openVpns(file: Uri?) {
        startActivity(Intent(this, WgMainActivity::class.java).apply { if (file != null) setDataAndType(file, contentResolver.getType(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) })
        finish()
    }

    private fun openPack(text: String) {
        startActivity(PacksActivity.forPack(this, text))
        finish()
    }

    private fun unlock() {
        val lock = MiscSettingsActivity.BioMetricType.fromValue(persistentState.biometricAuthType)
        val since = SystemClock.elapsedRealtime() - persistentState.biometricAuthTime
        if (!lock.enabled() || since in 0 until TimeUnit.MINUTES.toMillis(lock.mins.coerceAtLeast(0L))) {
            unlocked = true
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = finish()

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                persistentState.biometricAuthTime = SystemClock.elapsedRealtime()
                unlocked = true
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle(getString(R.string.hs_biometeric_title)).setSubtitle(getString(R.string.hs_biometeric_desc))
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .setConfirmationRequired(false).build()
        )
    }

    companion object {
        private const val SITE = "site"

        fun forSite(context: Context, site: String): Intent = Intent(context, ShareActivity::class.java).putExtra(SITE, site)
    }
}
