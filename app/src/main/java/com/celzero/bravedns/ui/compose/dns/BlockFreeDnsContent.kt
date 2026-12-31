// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.dns

import androidx.compose.foundation.background
import com.celzero.bravedns.ui.compose.simple.PageTitle
import com.celzero.bravedns.ui.compose.controls.*
import android.content.Context
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.celzero.bravedns.R
import com.celzero.bravedns.data.BlockFreeDnsItem
import com.celzero.bravedns.data.BlockFreeDnsType
import com.celzero.bravedns.ui.compose.themeColor
import androidx.compose.ui.text.style.TextAlign
import com.celzero.bravedns.ui.compose.wireguard.WgControlState

/** Mirrors the XML singleSelection + selectionRequired ChipGroup, in XML child order. */
internal class BlockFreeChipGroup {
    val ids = listOf(R.id.bfd_chip_all, R.id.bfd_chip_doh, R.id.bfd_chip_dot,
        R.id.bfd_chip_dnscrypt, R.id.bfd_chip_odoh, R.id.bfd_chip_dns_proxy)
    var checkedId by mutableIntStateOf(R.id.bfd_chip_all)
        private set
    private var listener: ((BlockFreeChipGroup, List<Int>) -> Unit)? = null
    fun setOnCheckedStateChangeListener(value: (BlockFreeChipGroup, List<Int>) -> Unit) { listener = value }
    fun check(id: Int) {
        if (id !in ids || id == checkedId) return
        checkedId = id
        listener?.invoke(this, listOf(id))
    }
    fun restore(id: Int) { check(id) }
}
internal class BlockFreeDnsPresentation(context: Context) {
    val bfdSelectedName = WgControlState(context)
    val bfdSelectedCard = WgControlState(context).apply { visibility = View.GONE }
    val bfdEmptyTxt = WgControlState(context).apply { visibility = View.GONE }
    val bfdFilterChipGroup = BlockFreeChipGroup()
}
internal class BlockFreeDnsListState(selectedKey: String, val onItemSelected: (BlockFreeDnsItem) -> Unit) {
    var items by mutableStateOf<List<BlockFreeDnsItem>>(emptyList())
        private set
    var selectedKey by mutableStateOf(selectedKey)
        private set
    fun submitList(value: List<BlockFreeDnsItem>) { items = value }
    fun updateSelectedKey(value: String) { selectedKey = value }
}

@Composable internal fun BlockFreeDnsContent(b: BlockFreeDnsPresentation, list: BlockFreeDnsListState) {
    val context = LocalContext.current
    Surface(color = themeColor(R.attr.background)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            PageTitle(stringResource(R.string.bfdm_heading))
            Text(stringResource(R.string.mk_dnsfree_text), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), color = themeColor(R.attr.primaryLightColorText), fontSize = 14.sp)
            if (b.bfdSelectedCard.visibility == View.VISIBLE) OriginalCardSurface(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), cornerRadius = 20.dp, elevation = 0.dp, containerColor = themeColor(R.attr.chipBgColorPositive)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.rt_filter_parent_selected) + ":", color = themeColor(R.attr.primaryTextColor), fontSize = 12.sp)
                    Text(b.bfdSelectedName.text.toString(), Modifier.padding(start = 6.dp), color = themeColor(R.attr.primaryTextColor), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val labels = listOf(stringResource(R.string.lbl_all), "Rethink", "DoH", "DoT", "DNSCrypt", "ODoH", stringResource(R.string.lbl_dp_abbr))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                b.bfdFilterChipGroup.ids.forEachIndexed { index, id ->
                    OriginalChip("activity_block_free_dns:" + context.resources.getResourceEntryName(id), b.bfdFilterChipGroup.checkedId == id, { b.bfdFilterChipGroup.check(id) }, { Text(labels[index]) }, Modifier.testTag("blockfree-filter-$id"))
                }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                items(list.items, key = { it.key }) { item ->
                    val checked = item.key == list.selectedKey
                    OriginalCardSurface(Modifier.fillMaxWidth(), cornerRadius = 20.dp, elevation = 0.dp) {
                        Row(Modifier.fillMaxWidth().testTag("blockfree-item-${item.key}").semantics { selected = checked }.clickable(role = Role.RadioButton) { list.onItemSelected(item) }.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.name, Modifier.weight(1f, false), color = themeColor(R.attr.primaryTextColor), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(when (item.type) { BlockFreeDnsType.SYSTEM -> stringResource(R.string.about_settings); BlockFreeDnsType.DNS_PROXY -> stringResource(R.string.lbl_dp_abbr); else -> item.type.label }, Modifier.padding(start = 10.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 3.dp), color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.labelMedium)
                                }
                                Text(if (item.type == BlockFreeDnsType.SYSTEM) stringResource(R.string.mk_dnsfree_network) else item.url, Modifier.padding(top = 10.dp), color = themeColor(R.attr.primaryLightColorText), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (checked) Icon(painterResource(R.drawable.ic_tick), null, Modifier.size(32.dp).padding(4.dp)) else Spacer(Modifier.size(32.dp))
                        }
                    }
                }
            }
            if (b.bfdEmptyTxt.visibility == View.VISIBLE) Text(stringResource(R.string.mk_dnsfree_none), Modifier.fillMaxWidth().padding(32.dp), color = themeColor(R.attr.primaryLightColorText), fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}
