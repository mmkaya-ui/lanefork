/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.activity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.service.EarlierDays
import com.celzero.bravedns.ui.compose.simple.EarlierActions
import com.celzero.bravedns.ui.compose.simple.EarlierContent
import kotlinx.coroutines.launch

/** Puts all settings back to how they were on an earlier day, see [EarlierDays]. */
class EarlierActivity : PlainActivity(), EarlierActions {
    private var days by mutableStateOf<List<EarlierDays.Day>?>(null)
    private var keep by mutableStateOf(true)

    @Composable
    override fun Content() {
        val state by EarlierDays.state.collectAsStateWithLifecycle()
        LaunchedEffect(state) {
            keep = persistentState.keepDays
            days = EarlierDays.list(applicationContext)
        }
        EarlierContent(days, state, keep, this)
    }

    override fun goBack(id: String) = EarlierDays.goBack(applicationContext, id)

    override fun saveNow() = EarlierDays.saveNow(applicationContext)

    override fun keep(on: Boolean) {
        keep = on
        lifecycleScope.launch {
            EarlierDays.turn(applicationContext, on)
            days = EarlierDays.list(applicationContext)
        }
    }
}
