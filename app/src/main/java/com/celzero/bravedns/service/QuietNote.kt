/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.celzero.bravedns.R
import com.celzero.bravedns.util.Utilities

/** A notification without a sound that can be turned off for good where it is. */
internal object QuietNote {
    /** [off]: turns this kind of note off. */
    fun show(context: Context, channel: String, id: Int, title: String, text: String, open: PendingIntent, off: Class<out BroadcastReceiver>) {
        if (Utilities.isAtleastT() && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Utilities.isAtleastO()) manager.createNotificationChannel(NotificationChannel(channel, title, NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        manager.notify(id, NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_icon)
            .setContentTitle(title)
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSilent(true).setAutoCancel(true).setLocalOnly(true)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.mk_weekly_off), PendingIntent.getBroadcast(context, 0, Intent(context, off), flags))
            .build())
    }

    fun remove(context: Context, id: Int) = context.getSystemService(NotificationManager::class.java).cancel(id)
}
