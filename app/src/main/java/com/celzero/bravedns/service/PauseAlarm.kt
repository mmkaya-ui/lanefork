/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/**
 * Ends a pause on time when [PauseTimer] cannot: its clock stands still while the phone sleeps, and
 * it is gone when Android closes the app in the meantime.
 */
object PauseAlarm {
    /** [at]: in SystemClock.elapsedRealtime(). Takes the place of the one before. */
    fun set(context: Context, at: Long) {
        alarms(context)?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, ring(context))
    }

    fun cancel(context: Context) {
        alarms(context)?.cancel(ring(context))
    }

    private fun alarms(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager?

    private fun ring(context: Context): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, Ring::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    class Ring : BroadcastReceiver(), KoinComponent {
        override fun onReceive(context: Context, intent: Intent?) {
            if (VpnController.isAppPaused()) {
                if (PauseTimer.end() <= SystemClock.elapsedRealtime()) VpnController.resumeApp()
            } else if (!VpnController.hasTunnel() && get<PersistentState>().getVpnEnabled()) {
                // Android closed the app while it was paused, and the VPN was never switched off
                VpnController.start(context, true)
            }
        }
    }
}
