// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.wireguard

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import android.app.Dialog
import android.view.View
import androidx.compose.runtime.Composable
import com.celzero.bravedns.R
import com.celzero.bravedns.ui.compose.simple.SwitchCard
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.celzero.bravedns.ui.compose.RethinkTheme

fun Dialog.setWgContent(activity: Activity, content: @Composable () -> Unit) {
    val view = ComposeView(context).apply {
        id = View.generateViewId()
        setViewTreeLifecycleOwner(activity as LifecycleOwner)
        setViewTreeSavedStateRegistryOwner(activity as SavedStateRegistryOwner)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        setContent { RethinkTheme { content() } }
    }
    setContentView(view)
}

@androidx.compose.runtime.Composable
fun WgHopContent(b: WgHopState) {
    androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            WgText(b.wgHopDialogHeading)
            b.wgHopRecyclerView.adapter?.Content(androidx.compose.ui.Modifier.weight(1f))
            SwitchCard("wait_for_hop", R.string.mk_hop_wait_title, R.string.mk_hop_wait_about, b.waits) { b.waits = it; b.onWaits(it) }
            WgAction(b.wgHopDialogOkButton, source = "dialog_wg_hop:wg_hop_dialog_ok_button")
        }
    }
}
