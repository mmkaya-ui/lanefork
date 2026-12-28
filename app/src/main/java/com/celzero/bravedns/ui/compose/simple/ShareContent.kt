/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.ui.compose.simple

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.celzero.bravedns.R
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SiteNames
import com.celzero.bravedns.ui.compose.lines.LineDot
import com.celzero.bravedns.ui.compose.lines.roadName
import com.celzero.bravedns.ui.compose.lines.roadState

sealed interface Shared {
    data object Nothing : Shared
    data class Site(val name: String) : Shared
    data class Config(val text: String) : Shared
    data class File(val uri: Uri) : Shared
    data class Pack(val text: String) : Shared
}

/** [done]: what was changed, once something was. */
@Composable
fun ShareContent(
    shared: Shared,
    map: RoadMap,
    done: String?,
    onLine: (String, String?) -> Unit,
    onAddVpn: (Shared) -> Unit,
    onPack: (String) -> Unit,
    onVpns: () -> Unit,
    onClose: () -> Unit
) {
    PlainScreen(when (shared) {
        is Shared.Site -> R.string.mk_share_label
        is Shared.Pack -> R.string.mk_packs
        Shared.Nothing -> R.string.mk_share_nothing
        else -> R.string.mk_share_vpn
    }) {
        when (shared) {
            Shared.Nothing -> Quiet(stringResource(R.string.mk_share_nothing_about))
            is Shared.Site -> SiteLines(shared.name, map, onLine, onVpns)
            is Shared.Pack -> {
                Quiet(stringResource(R.string.mk_share_pack_about))
                Button({ onPack(shared.text) }, Modifier.testTag("share_pack")) { Text(stringResource(R.string.mk_look)) }
            }
            else -> {
                Quiet(stringResource(R.string.mk_share_vpn_about))
                Button({ onAddVpn(shared) }, Modifier.testTag("share_add")) { Text(stringResource(R.string.mk_add_vpn)) }
            }
        }
        if (done != null) Text(done, Modifier.testTag("share_done"), style = MaterialTheme.typography.titleMedium)
        TextButton(onClose, Modifier.testTag("share_close")) { Text(stringResource(if (done == null) R.string.lbl_cancel else R.string.mk_done)) }
    }
}

@Composable
private fun SiteLines(site: String, map: RoadMap, onLine: (String, String?) -> Unit, onVpns: () -> Unit) {
    Text(site, style = MaterialTheme.typography.titleLarge)
    SiteNames.ownerOf(site)?.let { Quiet(it) }
    val now = map.roads.firstOrNull { site in it.sites }?.id
    PlainCard {
        map.roads.forEach { r ->
            Answer("share_${r.id}", r.id == now, roadName(r), roadState(r).takeIf { r.id != Roads.OUTSIDE }, { LineDot(r.id) }) { onLine(site, r.id) }
        }
        Answer("share_rest", now == null, stringResource(R.string.mk_with_rest), stringResource(R.string.mk_with_rest_site)) { onLine(site, null) }
    }
    if (map.vpns.isEmpty()) TextButton(onVpns) { Text(stringResource(R.string.mk_add_vpn)) }
    Quiet(stringResource(R.string.mk_share_parts))
}
