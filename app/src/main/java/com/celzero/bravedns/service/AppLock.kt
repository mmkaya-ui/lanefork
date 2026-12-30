/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.os.SystemClock
import com.celzero.bravedns.ui.activity.MiscSettingsActivity.BioMetricType
import java.util.concurrent.TimeUnit

/**
 * Whoever unlocked the app a moment ago need not do it again. When that was is only kept in
 * memory: the time since the start of the phone begins anew with each start, so a stored one could
 * match by chance.
 */
object AppLock {
    @Volatile private var openedAt: Long? = null

    fun isOpen(lock: BioMetricType): Boolean {
        if (!lock.enabled()) return true
        val at = openedAt ?: return false
        return SystemClock.elapsedRealtime() - at < TimeUnit.MINUTES.toMillis(lock.mins)
    }

    fun opened() {
        openedAt = SystemClock.elapsedRealtime()
    }

    fun close() {
        openedAt = null
    }
}
