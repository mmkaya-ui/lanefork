/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.util

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.core.app.LocaleManagerCompat

/**
 * Notifications and widgets are drawn without any screen, and a process that has not shown one yet
 * speaks the language of the phone, even if another one was chosen for this app.
 */
object AppLanguage {
    /** Makes everything outside of the screens use the language of the app. Costs little when it already does. */
    fun apply(app: Context) {
        val chosen = LocaleManagerCompat.getApplicationLocales(app)
        val wanted = (if (chosen.isEmpty) LocaleManagerCompat.getSystemLocales(app) else chosen).unwrap() as? LocaleList ?: return
        val now = app.resources.configuration.locales
        if (wanted.isEmpty || wanted[0] == now[0]) return
        // the languages of the phone, with the first one that this app speaks put in front by Android
        if (chosen.isEmpty && now.size() == wanted.size() && (0 until now.size()).all { wanted.indexOf(now[it]) >= 0 }) return
        val config = Configuration(app.resources.configuration).apply { setLocales(wanted) }
        @Suppress("DEPRECATION") // the only way that reaches the services and receivers as well
        app.resources.updateConfiguration(config, app.resources.displayMetrics)
        LocaleList.setDefault(app.resources.configuration.locales)
    }
}
