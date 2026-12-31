// Copyright 2026 mmkaya-ui / Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without
// written permission, see LICENSE.
package lanefork.leaktest

import android.net.LocalServerSocket
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.celzero.bravedns.net.go.GoVpnAdapter
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.ProxyManager
import com.celzero.bravedns.service.Roads
import com.celzero.bravedns.service.SimpleMode
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.wireguard.Config
import com.celzero.bravedns.wireguard.WgHopManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.util.Base64

/**
 * The hand of the leak test inside the phone: it does what a person would do on the screen, on the word of the
 * computer (leaktest/run.py), one order per connection. It ends with "quit".
 */
@RunWith(AndroidJUnit4::class)
class Lab {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings by lazy { GlobalContext.get().get<PersistentState>() }

    @Test
    fun obey() {
        LocalServerSocket("lanefork-leaktest").use { door ->
            while (true) {
                door.accept().use { c ->
                    val order = c.inputStream.bufferedReader().readLine().orEmpty()
                    if (order == "quit") return
                    val answer = runCatching { runBlocking { follow(order.split(' ')) } }.getOrElse { "error $it" }
                    c.outputStream.write((answer + "\n").toByteArray())
                }
            }
        }
    }

    private suspend fun follow(order: List<String>): String = when (order[0]) {
        "hello" -> "hello"
        // vpn <name> <configuration in base64>
        "vpn" -> {
            WireguardManager.addConfig(Config.parse(Base64.getDecoder().decode(order[2]).inputStream()), order[1])
            road(order[1])
        }
        "start" -> { settings.firstTimeLaunch = false; VpnController.start(context); until { VpnController.isOn() } }
        "stop" -> { VpnController.stop("leaktest", context); until { !VpnController.isOn() } }
        // the network's own name server, which is asked without encryption: so the recorder can read each name that goes outside
        "readable" -> GlobalContext.get().get<AppConfig>().let { it.enableSystemDns(); it.isSystemDns().toString() }
        "rest" -> SimpleMode.moveRest(road(order[1])).toString()
        // app <uid> <road, or - for none of its own>
        "app" -> Roads.moveApp(order[1].toInt(), order[2].takeIf { it != "-" }?.let { road(it) }).toString()
        "site" -> Roads.moveSite(order[1], order[2].takeIf { it != "-" }?.let { road(it) }).toString()
        // the simple view, as after installing, and its answer to "when the VPN drops"
        "wait" -> { SimpleMode.turn(true); SimpleMode.setStopOnDrop(order[1] == "yes"); "true" }
        // through <vpn> <the vpn in between, or - for none>
        "through" -> {
            val (vpn, old) = number(order[1]).let { it to WgHopManager.getHop(it).removePrefix(ProxyManager.ID_WG_BASE).toIntOrNull() }
            (if (order[2] != "-") WgHopManager.hop(vpn, number(order[2])) else WgHopManager.removeHop(vpn, old!!)).toString()
        }
        // whether it waits for the one in between
        "strict" -> { WireguardManager.setWaitForHop(order[1] == "yes"); "true" }
        "state" -> Roads.read().let { m ->
            "running=${m.running} " + m.roads.joinToString(" ") { "${it.name.ifEmpty { "outside" }}=${it.state}${if (it.takesRest) "+rest" else ""}${if (it.waits) "+waits" else ""}" }
        }
        // what each thread of the engine is doing, for when something hangs
        "stack" -> Base64.getEncoder().encodeToString(GoVpnAdapter.printStack().toByteArray())
        else -> "error unknown order"
    }

    private suspend fun number(name: String): Int = road(name).removePrefix(ProxyManager.ID_WG_BASE).toInt()

    private suspend fun road(name: String): String =
        if (name == "outside") Roads.OUTSIDE
        else Roads.read().roads.first { it.name == name }.id

    private suspend fun until(done: () -> Boolean): String {
        repeat(150) { if (done()) return "true"; delay(100) }
        return "false"
    }
}
