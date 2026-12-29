/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.BuildConfig

/**
 * Google Play wants people to agree, on a screen of its own, before a VPN app passes on what they open. In that edition
 * no VPN starts before. The whole app has no such screen.
 */
object VpnNotice {
    fun isOwed(state: PersistentState): Boolean = BuildConfig.VPN_NOTICE && state.vpnNoticeOwed

    fun agree(state: PersistentState) {
        state.vpnNoticeOwed = false
    }
}
