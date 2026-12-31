/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.ui.compose.simple

import androidx.compose.ui.graphics.Color
import com.celzero.bravedns.ui.compose.lines.LaneHero
import com.celzero.bravedns.ui.compose.lines.HeroButton
import com.celzero.bravedns.ui.compose.lines.stationsOf
import com.celzero.bravedns.ui.compose.lines.Moving
import com.celzero.bravedns.ui.activity.LayersActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import org.koin.core.context.GlobalContext
import com.celzero.bravedns.ui.activity.MoveInActivity
import com.celzero.bravedns.service.PersistentState
import android.Manifest
import android.content.ActivityNotFoundException
import com.celzero.bravedns.service.NewVersion
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.celzero.bravedns.R
import com.celzero.bravedns.service.HomeDns
import com.celzero.bravedns.service.RoadApp
import com.celzero.bravedns.service.RoadMap
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.ui.activity.MoreActivity
import com.celzero.bravedns.ui.activity.RouteMapActivity
import com.celzero.bravedns.ui.activity.VpnServersActivity
import com.celzero.bravedns.ui.activity.WgMainActivity
import com.celzero.bravedns.ui.activity.WhyActivity
import com.celzero.bravedns.util.Utilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LOOK_EVERY_MS = 10_000L

/** Runs [read] when the screen is shown and now and then after that, but never in the background. */
@Composable
internal fun WhileVisible(read: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(read)
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                latest()
                delay(LOOK_EVERY_MS)
            }
        }
    }
}

/** Whether the simple view is the one to show; follows a change at once. */
@Composable
internal fun isSimpleView(): Boolean {
    val changes by SimpleMode.changes.collectAsStateWithLifecycle()
    return remember(changes) { SimpleMode.isOn() }
}

private class SimpleHomeState(private val context: Context, private val scope: CoroutineScope) {
    var state by mutableStateOf<SimpleMode.State?>(null)
    var apps by mutableStateOf<List<RoadApp>>(emptyList())
    var router by mutableStateOf<String?>(null)
    private var asked = false

    suspend fun read() {
        state = SimpleMode.read()
        if (apps.isEmpty()) apps = Roads.apps()
        if (asked) return
        asked = true
        router = withContext(Dispatchers.IO) { findRouter() }
    }

    fun change(what: suspend () -> Boolean) {
        scope.launch {
            if (!what()) Utilities.showToastUiCentered(context, context.getString(R.string.mk_vpn_failed), Toast.LENGTH_LONG)
            state = SimpleMode.read()
        }
    }

    // without the permission the router cannot be asked, so it is offered on trust
    private fun findRouter(): String? {
        val address = HomeDns.findRouter(context)?.let(HomeDns::parseServer) ?: return null
        return address.takeIf { !mayAskRouter(context) || HomeDns.test(context, it) != null }
    }
}

private fun mayAskRouter(context: Context): Boolean =
    !Utilities.isAtleast37() ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/** The home screen in simple mode. [onStartOrStop] also asks Android for what it needs. */
@Composable
fun SimpleHome(running: Boolean, onStartOrStop: () -> Unit, onPause: (Int) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val home = remember { SimpleHomeState(context, scope) }
    WhileVisible(home::read)
    LaunchedEffect(running) { if (home.state != null) home.read() }
    fun useRouter() {
        val server = home.router ?: return
        home.change { SimpleMode.setRouterFilter(server); true }
    }
    val settings = remember { GlobalContext.get().get<PersistentState>() }
    var offerMove by remember { mutableStateOf(!settings.moveInOver && MoveInActivity.rethink(context) != null) }
    val newer = rememberNewer()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) useRouter() }
    val act = remember(home, onStartOrStop, onPause) {
        object : SimpleActions {
            override fun startOrStop() = onStartOrStop()
            override fun pause(minutes: Int) = onPause(minutes)
            override fun openLayers() = context.startActivity(LayersActivity.intent(context))
            override fun setBlocking(level: SimpleMode.Blocking) = home.change { SimpleMode.setBlocking(level); true }
            override fun setVpnFor(what: SimpleMode.VpnFor, vpn: String?) = home.change { SimpleMode.setVpnFor(what, vpn) }
            override fun setStopOnDrop(stop: Boolean) = home.change { SimpleMode.setStopOnDrop(stop); true }
            override fun setRouterFilter(on: Boolean) {
                if (!on) home.change { SimpleMode.setRouterFilter(null); true }
                else if (mayAskRouter(context)) useRouter()
                else permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
            override fun moveApps(uids: Set<Int>, road: String?) = home.change { uids.all { Roads.moveApp(it, road) } }
            override fun moveSite(site: String, road: String?): Boolean {
                val name = Roads.siteOf(site) ?: return false
                home.change { Roads.moveSite(name, road) }
                return true
            }
            override fun addVpn() = context.startActivity(Intent(context, WgMainActivity::class.java))
            override fun changeServer(road: String) {
                Roads.idOf(road)?.let { context.startActivity(VpnServersActivity.intent(context, it)) }
            }
            override fun openMap() = context.startActivity(Intent(context, RouteMapActivity::class.java))
            override fun openWhy() = context.startActivity(Intent(context, WhyActivity::class.java))
            override fun newVersion(yes: Boolean) = newer.answer(yes)
            override fun moveIn(yes: Boolean) {
                if (yes) context.startActivity(Intent(context, MoveInActivity::class.java))
                else { settings.moveInOver = true; offerMove = false }
            }
            override fun openMore() = context.startActivity(Intent(context, MoreActivity::class.java))
            override fun openAdvanced() = SimpleMode.turn(false)
        }
    }
    val state = home.state ?: return
    val suggestions = remember(home.apps) { home.apps.filter { SimpleMode.dislikesVpns(it.packageName) } }
    SimpleHomeContent(state, running, home.apps, suggestions, home.router?.substringBeforeLast(':'), act, offerMove, newer.version)
}

private class Newer(private val context: Context) {
    var version by mutableStateOf<String?>(null)

    fun answer(yes: Boolean) {
        if (!yes) {
            NewVersion.later()
            version = null
        } else try {
            context.startActivity(NewVersion.page())
        } catch (_: ActivityNotFoundException) {
            Utilities.showToastUiCentered(context, context.getString(R.string.mk_version_no_browser), Toast.LENGTH_LONG)
        }
    }
}

@Composable
private fun rememberNewer(): Newer {
    val context = LocalContext.current
    val newer = remember { Newer(context) }
    WhileVisible { newer.version = NewVersion.waiting() }
    return newer
}

/** The dark top of the advanced home screen: the same lines as in the simple view. */
@Composable
fun AdvancedHero(title: String, note: String, running: Boolean, onTitle: () -> Unit) {
    val context = LocalContext.current
    var map by remember { mutableStateOf(RoadMap()) }
    WhileVisible { map = Roads.read() }
    AdvancedHeroContent(title, note, running, map, onTitle, { context.startActivity(Intent(context, MoreActivity::class.java)) }) {
        context.startActivity(Intent(context, RouteMapActivity::class.java))
    }
}

@Composable
internal fun AdvancedHeroContent(title: String, note: String, running: Boolean, map: RoadMap, onTitle: () -> Unit, onMore: () -> Unit, onMap: () -> Unit) {
    LaneHero(title, note, stationsOf(map, running, stringResource(R.string.mk_road_off)), color = if (running) Color.White else Paint.Amber, onTitle = onTitle,
        top = { HeroButton(LaneIcons.Search, stringResource(R.string.mk_more), "adv_more", onMore) }, onStation = { onMap() })
}

/** What the advanced home screen shows above its own cards. */
@Composable
fun AdvancedHomeTop() {
    val context = LocalContext.current
    val newer = rememberNewer()
    newer.version?.let { v -> NewVersionCard(v, newer::answer) }
    AdvancedHomeTopContent({ SimpleMode.turn(true) }) { context.startActivity(Intent(context, WhyActivity::class.java)) }
}

@Composable
internal fun AdvancedHomeTopContent(onSimple: () -> Unit, onWhy: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Small(R.string.mk_why_button, "adv_why", onWhy)
        Small(R.string.mk_simple, "to_simple", onSimple)
    }
}

@Composable
private fun Small(text: Int, tag: String, onClick: () -> Unit) {
    FilledTonalButton(onClick, Modifier.testTag(tag), contentPadding = PaddingValues(horizontal = 14.dp)) { Text(stringResource(text)) }
}
