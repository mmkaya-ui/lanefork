// Changed for Rethink Multi in 2026, see NOTICE.
/*
 * Copyright 2021 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.ui

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import android.os.Bundle
import android.provider.Settings
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowInsetsControllerCompat
import android.content.ActivityNotFoundException
import android.widget.Toast
import com.celzero.bravedns.util.Utilities.showToastUiCentered
import com.celzero.bravedns.R
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.ui.activity.AppInfoActivity
import com.celzero.bravedns.ui.activity.AppInfoActivity.Companion.INTENT_UID
import com.celzero.bravedns.ui.activity.AppListActivity
import com.celzero.bravedns.ui.activity.AppLockActivity
import com.celzero.bravedns.ui.activity.MiscSettingsActivity.BioMetricType
import com.celzero.bravedns.ui.activity.PauseActivity
import com.celzero.bravedns.ui.activity.TunnelSettingsActivity
import com.celzero.bravedns.ui.activity.WgMainActivity
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.Themes.Companion.getCurrentTheme
import com.celzero.bravedns.util.Utilities.isAtleastQ
import com.celzero.bravedns.util.handleFrostEffectIfNeeded
import com.celzero.bravedns.ui.compose.wireguard.WgAlertDialogBuilder
import org.koin.android.ext.android.inject

class NotificationHandlerActivity: BaseActivity() {

    private val persistentState by inject<PersistentState>()

    companion object {
        // Biometric authentication timeout durations (in milliseconds)
        private const val BIOMETRIC_TIMEOUT_FIVE_MIN_MS = 5L * 60L * 1000L
        private const val BIOMETRIC_TIMEOUT_FIFTEEN_MIN_MS = 15L * 60L * 1000L
    }

    enum class TrampolineType {
        USAGE_ACCESS_DIALOG,
        NEW_APP_INSTALL_DIALOG,
        HOME_SCREEN_ACTIVITY,
        PAUSE_ACTIVITY,
        WIREGUARD_ACTIVITY,
        BOOTSTRAP_DNS_UNREACHABLE,
        NONE
    }

    private fun Context.isDarkThemeOn(): Boolean {
        return resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                UI_MODE_NIGHT_YES
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // apply theme before super.onCreate to ensure proper dialog inflation
        theme.applyStyle(getCurrentTheme(isDarkThemeOn(), persistentState.theme), true)
        super.onCreate(savedInstanceState)
        handleFrostEffectIfNeeded(persistentState.theme)

        // This is a trampoline activity that shows dialogs but no actual UI
        setContentView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {}
        })
        window.decorView.alpha = 0f // Make it invisible

        if (isAtleastQ()) {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.isAppearanceLightNavigationBars = Themes.isActivityLightTheme(isDarkThemeOn(), persistentState.theme)
            window.isNavigationBarContrastEnforced = false
        }
        handleNotificationIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNotificationIntent(intent)
    }

    // In two-cases (accessibility failure/new app install action), the app directly launches
    // firewall activity from notification action. Need to handle the pause state for those cases
    @Suppress("DEPRECATION")
    private fun handleNotificationIntent(intent: Intent) {
        if (isAppLocked()) {
            trampoline(TrampolineType.NONE, intent)
            return
        }

        // these screens also open while the VPN is off
        val vpnOptionalType =
            when {
                isBootstrapDnsUnreachableIntent(intent) -> TrampolineType.BOOTSTRAP_DNS_UNREACHABLE
                else -> null
            }
        if (vpnOptionalType != null) {
            trampoline(vpnOptionalType, intent)
            return
        }

        // app not started launch home screen
        if (!VpnController.isOn()) {
            trampoline(TrampolineType.NONE, intent)
            return
        }

        if (VpnController.isAppPaused()) {
            trampoline(TrampolineType.PAUSE_ACTIVITY, intent)
            return
        }

        val t =
            if (isUsageAccessIntent(intent)) {
                TrampolineType.USAGE_ACCESS_DIALOG
            } else if (isNewAppInstalledIntent(intent)) {
                TrampolineType.NEW_APP_INSTALL_DIALOG
            } else if (isWireGuardIntent(intent)) {
                TrampolineType.WIREGUARD_ACTIVITY
            } else {
                TrampolineType.NONE
            }
        trampoline(t, intent)
    }

    private fun trampoline(trampolineType: TrampolineType, intent: Intent) {
        Logger.i(LOG_TAG_UI, "act on notification, notification type: $trampolineType")
        when (trampolineType) {
            TrampolineType.USAGE_ACCESS_DIALOG -> {
                askForUsageAccess()
            }
            TrampolineType.NEW_APP_INSTALL_DIALOG -> {
                // navigate to all apps screen
                launchFirewallActivityAndFinish(intent)
            }
            TrampolineType.HOME_SCREEN_ACTIVITY -> {
                launchHomeScreenAndFinish()
            }
            TrampolineType.PAUSE_ACTIVITY -> {
                showAppPauseDialog(trampolineType, intent)
            }
            TrampolineType.WIREGUARD_ACTIVITY -> {
                launchWireGuardActivityAndFinish()
            }
            TrampolineType.BOOTSTRAP_DNS_UNREACHABLE -> {
                launchBootstrapDnsSettingsAndFinish()
            }
            TrampolineType.NONE -> {
                launchHomeScreenAndFinish()
            }
        }
    }

        private fun launchBootstrapDnsSettingsAndFinish() {
            val intent = Intent(this, TunnelSettingsActivity::class.java).apply {
                putExtra(TunnelSettingsActivity.EXTRA_OPEN_BOOTSTRAP_DNS, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(intent)
            finish()
        }

    private fun isAppLocked(): Boolean {
        val authType = persistentState.biometricAuthType
        if (authType == BioMetricType.OFF.action) return false

        val lastAuthTime = persistentState.biometricAuthTime
        if (BioMetricType.FIVE_MIN.action == authType) {
            if (System.currentTimeMillis() - lastAuthTime < BIOMETRIC_TIMEOUT_FIVE_MIN_MS) return false
        } else if (BioMetricType.FIFTEEN_MIN.action == authType) {
            if (System.currentTimeMillis() - lastAuthTime < BIOMETRIC_TIMEOUT_FIFTEEN_MIN_MS) return false
        }

        return true
    }

        private fun launchHomeScreenAndFinish() {
            // handle the app lock state then launch home screen
            val intent = Intent(this, AppLockActivity::class.java)
            intent.setPackage(this.packageName)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            startActivity(intent)
            finish()
        }

        private fun launchWireGuardActivityAndFinish() {
            val intent = Intent(this, WgMainActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            startActivity(intent)
            finish()
        }

        private fun launchFirewallActivityAndFinish(recvIntent: Intent) {
        // TODO: handle the app lock state then launch firewall activity
        val uid = recvIntent.getIntExtra(Constants.NOTIF_INTENT_EXTRA_APP_UID, Int.MIN_VALUE)
        Logger.d(LOG_TAG_VPN, "notification intent - new app installed, uid: $uid")
        if (uid > 0) {
            val intent = Intent(this, AppInfoActivity::class.java)
            intent.putExtra(INTENT_UID, uid)
            startActivity(intent)
            finish()
        } else {
            val intent = Intent(this, AppListActivity::class.java)
            startActivity(intent)
            finish()
        }
    }

    private fun askForUsageAccess() {
        val builder = WgAlertDialogBuilder(this, R.style.App_Dialog_NoDim)
        builder.setTitle(R.string.usage_access_title)
        builder.setMessage(R.string.usage_access_explanation)
        builder.setPositiveButton(getString(R.string.usage_access_open_settings)) { _, _ ->
            try {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                Logger.w(LOG_TAG_UI, "no usage access settings: ${e.message}", e)
                showToastUiCentered(this, getString(R.string.usage_access_open_failed), Toast.LENGTH_LONG)
            }
            finish()
        }
        builder.setNegativeButton(getString(R.string.lbl_cancel)) { _, _ -> finish() }
        builder.setCancelable(false)
        builder.create().show()
    }

    private fun showAppPauseDialog(trampolineType: TrampolineType, intent: Intent) {
        val builder = WgAlertDialogBuilder(this, R.style.App_Dialog_NoDim)

        builder.setTitle(R.string.notif_dialog_pause_dialog_title)
        builder.setMessage(R.string.notif_dialog_pause_dialog_message)

        builder.setCancelable(false)
        builder.setPositiveButton(R.string.notif_dialog_pause_dialog_positive) { _, _ ->
            VpnController.resumeApp()

            trampoline(trampolineType, intent)
        }

        builder.setNegativeButton(R.string.notif_dialog_pause_dialog_negative) { _, _ -> finish() }

        builder.setNeutralButton(R.string.notif_dialog_pause_dialog_neutral) { _, _ ->
            startActivity(Intent().setClass(this, PauseActivity::class.java))
            finish()
        }

        builder.create().show()
    }

    /* checks if the notification about lost usage access was tapped; intent sent from notification */
    private fun isUsageAccessIntent(intent: Intent): Boolean {
        if (intent.extras == null) return false

        val what = intent.extras?.getString(Constants.NOTIF_INTENT_EXTRA_USAGE_ACCESS_NAME)
        return Constants.NOTIF_INTENT_EXTRA_USAGE_ACCESS_VALUE == what
    }

    /* checks if its a new-app-installed intent sent from notification */
    private fun isNewAppInstalledIntent(intent: Intent): Boolean {
        if (intent.extras == null) return false

        val what = intent.extras?.getString(Constants.NOTIF_INTENT_EXTRA_NEW_APP_NAME)
        return Constants.NOTIF_INTENT_EXTRA_NEW_APP_VALUE == what
    }

    private fun isWireGuardIntent(intent: Intent): Boolean {
        if (intent.extras == null) return false
        val what = intent.extras?.getString(Constants.NOTIF_WG_PERMISSION_NAME)
        return Constants.NOTIF_WG_PERMISSION_VALUE == what
    }

    private fun isBootstrapDnsUnreachableIntent(intent: Intent): Boolean {
        if (intent.extras == null) return false
        val what = intent.extras?.getString(Constants.NOTIF_INTENT_EXTRA_BOOTSTRAP_DNS_NAME)
        return Constants.NOTIF_INTENT_EXTRA_BOOTSTRAP_DNS_VALUE == what
    }
}
