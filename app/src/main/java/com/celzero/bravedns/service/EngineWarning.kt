/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.celzero.bravedns.R
import com.celzero.bravedns.database.EventSource
import com.celzero.bravedns.database.EventType
import com.celzero.bravedns.database.Severity
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.UIUtils.getAccentColor
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.notifySafely
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/** What the network engine wants the user to know, whichever way it says so. */
object EngineWarning : KoinComponent {

    const val CHANNEL = "warning"
    private const val MAX_DETAIL = 200

    /** The engine only sends these when it has failed, so it is started again as well. */
    fun report(context: Context, via: String, message: String) {
        val detail = message.replace('\n', ' ').trim().take(MAX_DETAIL)
        if (detail.isNotEmpty()) notify(context, BraveVPNService.NW_ENGINE_NOTIFICATION_ID, message)
        Logger.w(LOG_TAG_VPN, "the engine warns ($via): $detail")
        runCatching { get<EventLogger>() }.getOrNull()?.log(
            EventType.VPN_ERROR,
            Severity.CRITICAL,
            "firestack user alert ($via)",
            EventSource.VPN,
            userAction = false,
            details = "msg: $detail"
        )
        VpnController.onEngineFailure("goNotif($via): $detail")
    }

    fun notify(context: Context, id: Int, title: String, text: String? = null) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(context, manager)
        val open =
            Utilities.getActivityPendingIntent(
                context,
                Utilities.getMainActivityIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                mutable = false
            )
        val note =
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_icon)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(text?.let { NotificationCompat.BigTextStyle().bigText(it) })
                .setContentIntent(open)
                .setAutoCancel(true)
                .setColor(ContextCompat.getColor(context, getAccentColor(Themes.SYSTEM_DEFAULT.id)))
        manager.notifySafely(id, note.build())
    }

    /** Android drops, without a word, what is sent to a channel that does not exist. */
    fun ensureChannel(context: Context, manager: NotificationManager) {
        if (!Utilities.isAtleastO()) return
        val name = context.getString(R.string.notif_channel_vpn_failure)
        val channel = NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_HIGH)
        channel.description = context.getString(R.string.notif_channel_desc_vpn_failure)
        manager.createNotificationChannel(channel)
    }
}
