// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.about

import android.content.Context
import android.view.View
import androidx.compose.runtime.*
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.wireguard.WgControlState

/** Observable presentation only; controllers retain all account, profile and export work. */
class AboutState(context: Context) {
    val fhsTitleRethink = WgControlState(context).apply { text = context.getText(R.string.app_name_small_case); isAllCaps = true }
    val progressLayout = WgControlState(context).apply { visibility = View.GONE }
    val aboutCrashLog = WgControlState(context).apply { text = context.getText(R.string.about_bug_report); imageResource = R.drawable.ic_android_icon }
    val aboutAppContributors = WgControlState(context).apply { text = context.getText(R.string.about_rethink_authors); imageResource = R.drawable.ic_authors }
    val aboutGithub = WgControlState(context).apply { text = context.getText(R.string.about_github); imageResource = R.drawable.ic_github }
    val aboutPrivacy = WgControlState(context).apply { text = context.getText(R.string.about_privacy); imageResource = R.drawable.ic_device_lock }
    val aboutLicences = WgControlState(context).apply { text = context.getText(R.string.licences_title); imageResource = R.drawable.ic_event_note }
    val aboutAppInfo = WgControlState(context).apply { text = context.getText(R.string.about_settings_app_info); imageResource = R.drawable.ic_app_info }
    val aboutVpnProfile = WgControlState(context).apply { text = context.getText(R.string.about_settings_vpn_profile); imageResource = R.drawable.ic_about_key }
    val aboutAppNotification = WgControlState(context).apply { text = context.getText(R.string.about_settings_notification); imageResource = R.drawable.ic_notification }
    val aboutStats = WgControlState(context).apply { text = context.getText(R.string.title_statistics); imageResource = R.drawable.ic_log_level }
    val aboutProc = WgControlState(context).apply { text = context.getText(R.string.title_proc); imageResource = R.drawable.ic_proc }
    val aboutStackTrace = WgControlState(context).apply { text = context.getText(R.string.settings_gologger_dialog_option_6); imageResource = R.drawable.ic_stack_trace }
    val aboutMemoryProfile = WgControlState(context).apply { text = "Profile Memory"; imageResource = R.drawable.ic_profile_memory }
    val aboutDbStats = WgControlState(context).apply { text = context.getText(R.string.title_database_dump); imageResource = R.drawable.ic_backup }
    val aboutConsoleLogs = WgControlState(context).apply { text = context.getText(R.string.console_log_title); imageResource = R.drawable.ic_app_log }
    val aboutEventLogs = WgControlState(context).apply { text = context.getText(R.string.event_logs_title); imageResource = R.drawable.ic_event_note }
    val aboutAppVersion = WgControlState(context)
    val aboutLicense = WgControlState(context).apply { text = context.getText(R.string.about_license) }
}
