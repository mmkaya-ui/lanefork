/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.activity.AppLockActivity
import com.celzero.bravedns.ui.activity.MiscSettingsActivity
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** A quick settings tile that switches one VPN on or off. Android wants a class for each tile. */
@RequiresApi(Build.VERSION_CODES.N)
abstract class VpnTileService(private val index: Int) : TileService(), KoinComponent {
    private val persistentState by inject<PersistentState>()
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    class First : VpnTileService(0)
    class Second : VpnTileService(1)
    class Third : VpnTileService(2)

    override fun onStartListening() {
        super.onStartListening()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch { draw() }
    }

    override fun onStopListening() {
        scope.cancel()
        super.onStopListening()
    }

    private suspend fun road(): Road? = Roads.read().vpns.getOrNull(index)

    private suspend fun draw() {
        val road = road()
        val tile = qsTile ?: return
        tile.label = road?.name ?: getString(R.string.mk_tile_none, index + 1)
        tile.state = when {
            road == null -> Tile.STATE_UNAVAILABLE
            road.state == Road.State.OFF -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        if (Utilities.isAtleastQ()) {
            tile.subtitle = when (road?.state) {
                null -> ""
                Road.State.OFF -> getString(R.string.mk_road_off)
                Road.State.STARTING -> getString(R.string.mk_road_starting)
                Road.State.RUNS -> getString(R.string.mk_road_runs)
                Road.State.DOWN -> getString(if (road.waits) R.string.mk_road_down_waits else R.string.mk_road_down_out)
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val locked = MiscSettingsActivity.BioMetricType.fromValue(persistentState.biometricAuthType).enabled()
        if (locked || !VpnController.isOn()) openApp() else if (isLocked) unlockAndRun(::switch) else switch()
    }

    private fun switch() {
        scope.launch {
            val road = road() ?: return@launch
            val id = Roads.idOf(road.id) ?: return@launch
            val m = WireguardManager.getAllMappings().find { it.id == id } ?: return@launch
            // apps that wait for this VPN when it drops also wait while it is switched off here
            if (m.isActive) WireguardManager.setUse(id, active = false, catchAll = m.isCatchAll, lockdown = m.isLockdown)
            else Roads.turnOn(road.id)
            draw()
        }
    }

    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, AppLockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Utilities.isAtleastU()) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        val ALL = listOf(First::class.java, Second::class.java, Third::class.java)
    }
}
