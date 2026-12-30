/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_PROXY
import com.celzero.bravedns.net.go.GoVpnAdapter
import com.celzero.bravedns.net.go.RemoteServiceConfig
import com.celzero.firestack.backend.Backend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/**
 * Shuts each VPN for a moment and tries to get out all the same, in two ways:
 *
 * - asks the code that gives every connection its road where the apps and websites of that VPN
 *   would go now;
 * - sends a real lookup into the shut VPN, over the same engine that carries the apps.
 *
 * It cannot see what Android itself does before the VPN service of this app runs, as while the
 * phone starts. That is what Android's "Block connections without VPN" is for.
 */
object LeakTest {
    enum class Verdict {
        /** nothing goes anywhere until the VPN is back */
        WAITS,
        /** goes outside, as the user chose for this VPN */
        LET_OUT,
        /** goes over another VPN that was chosen too */
        OTHER_VPN,
        /** would go outside although it should wait */
        LEAKS
    }

    data class Check(val name: String, val isSite: Boolean, val verdict: Verdict)

    /**
     * [worked]: the lookup was answered while the VPN was open. Without that, silence afterwards
     * proves nothing. [silent]: no answer came through the shut VPN.
     */
    data class Result(val road: Road, val worked: Boolean, val silent: Boolean, val checks: List<Check>) {
        val passed: Boolean get() = silent && checks.none { it.verdict == Verdict.LEAKS }
    }

    sealed interface State {
        data object Idle : State
        data class Running(val name: String) : State
        data class Done(val results: List<Result>) : State
    }

    private const val HOST = "127.0.0.1"
    private const val SERVER = "9.9.9.9"
    private const val DNS_PORT = 53
    internal const val HTTPS = 443
    private const val TIMEOUT_MS = 5000
    private const val SETTLE_MS = 400L
    private const val MAX_APPS = 25
    // an address that is set aside for examples, as only the road counts
    internal const val ANY_IP = "203.0.113.7"

    /** The roads that can be tested: those in use. */
    fun testable(map: RoadMap): List<Road> =
        if (map.running) map.vpns.filter { it.state != Road.State.OFF && (it.takesRest || it.apps.isNotEmpty() || it.sites.isNotEmpty()) } else emptyList()

    suspend fun run(onStep: (String) -> Unit): List<Result> = withContext(Dispatchers.IO) {
        val map = Roads.read()
        testable(map).map { road ->
            onStep(road.name)
            test(road, map)
        }
    }

    private suspend fun test(road: Road, map: RoadMap): Result {
        val login = randomText()
        val key = randomText()
        val sharing = VpnController.areGuestProxiesRunning()
        // the way in for the lookup; not while the VPN is shared, as both use the same one
        val port = if (sharing) null
        else VpnController.startGuestProxy(GoVpnAdapter.RemoteServiceType.SOCKS5, RemoteServiceConfig(userName = login, password = key), HOST, road.id)
        try {
            val worked = port != null && isAnswered(port, login, key)
            VpnController.pauseWireGuardProxy(road.id)
            delay(SETTLE_MS)
            val silent = port == null || !isAnswered(port, login, key)
            return Result(road, worked, silent, checks(road, map))
        } finally {
            withContext(NonCancellable) {
                VpnController.resumeWireGuardProxy(road.id)
                if (port != null) VpnController.stopGuestProxies()
            }
        }
    }

    private suspend fun checks(road: Road, map: RoadMap): List<Check> {
        val given = map.roads.flatMap { it.apps }.map { it.uid }.toSet()
        // when the VPN takes the rest, a few of those apps stand for all of them
        val rest = if (road.takesRest) Roads.apps().filter { it.uid !in given }.take(MAX_APPS - road.apps.size.coerceAtMost(MAX_APPS)) else emptyList()
        val apps = (road.apps + rest).take(MAX_APPS).mapNotNull { app ->
            VpnController.roadsFor(app.uid, "", ANY_IP, HTTPS)?.let { Check(app.name, false, judge(it, road)) }
        }
        val anyApp = Roads.apps().firstOrNull { it.uid !in given }?.uid
        val sites = if (anyApp == null) emptyList() else road.sites.mapNotNull { site ->
            // a website waits for its VPN whatever is set for the VPN itself
            VpnController.roadsFor(anyApp, site, ANY_IP, HTTPS)?.let { Check(site, true, judge(it, road.copy(waits = true))) }
        }
        return apps + sites
    }

    internal fun judge(ids: List<String>, road: Road): Verdict {
        val vpns = ids.filter { Roads.idOf(it) != null }
        return when {
            // the tunnel takes "nothing said" for "outside"
            ids.isEmpty() || ids.any { it == Backend.Exit || it == Backend.Base || it == Backend.Auto } -> if (road.waits) Verdict.LEAKS else Verdict.LET_OUT
            vpns.any { it != road.id } -> Verdict.OTHER_VPN
            else -> Verdict.WAITS
        }
    }

    /** Whether a lookup that is sent through the proxy comes back with an answer. */
    internal fun isAnswered(port: Int, login: String, key: String, server: String = SERVER): Boolean =
        try {
            Socket().use { s ->
                s.soTimeout = TIMEOUT_MS
                s.connect(InetSocketAddress(HOST, port), TIMEOUT_MS)
                val out = s.getOutputStream()
                val answer = DataInputStream(s.getInputStream())
                out.write(byteArrayOf(5, 1, 2)) // version 5, one way to log in: name and password
                if (answer.readByte().toInt() != 5 || answer.readByte().toInt() != 2) return false
                out.write(byteArrayOf(1, login.length.toByte()) + login.toByteArray() + byteArrayOf(key.length.toByte()) + key.toByteArray())
                answer.readByte()
                if (answer.readByte().toInt() != 0) return false
                out.write(byteArrayOf(5, 1, 0, 1) + InetAddress.getByName(server).address + byteArrayOf(0, DNS_PORT.toByte()))
                val reply = ByteArray(4).also(answer::readFully)
                if (reply[1].toInt() != 0) return false
                answer.skipBytes(when (reply[3].toInt()) { 1 -> 4; 4 -> 16; else -> answer.readUnsignedByte() } + 2)
                // over tcp, a lookup begins with its length
                out.write(byteArrayOf(0, HomeDns.TEST_QUERY.size.toByte()) + HomeDns.TEST_QUERY)
                val length = answer.readUnsignedShort()
                length >= 12 && answer.readByte() == HomeDns.TEST_QUERY[0] && answer.readByte() == HomeDns.TEST_QUERY[1]
            }
        } catch (e: IOException) {
            Logger.i(LOG_TAG_PROXY, "leak test: no answer, ${e.message}")
            false
        }

    private fun randomText(): String {
        val from = "abcdefghijkmnpqrstuvwxyz23456789"
        val random = SecureRandom()
        return String(CharArray(16) { from[random.nextInt(from.length)] })
    }
}
