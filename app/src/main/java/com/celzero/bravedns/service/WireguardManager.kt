// Changed for Lanefork in 2026, see NOTICE.
/*
 * Copyright 2023 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_PROXY
import android.content.Context
import android.text.format.DateUtils
import com.celzero.bravedns.backup.BackupHelper.Companion.TEMP_WG_DIR
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.data.SsidItem
import com.celzero.bravedns.database.WgConfigFiles
import com.celzero.bravedns.database.WgConfigFilesImmutable
import com.celzero.bravedns.database.WgConfigFilesRepository
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.bravedns.util.Constants.Companion.WIREGUARD_FOLDER_NAME
import com.celzero.bravedns.util.UIUtils.getRelativeTimeSpan
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.uninterrupted
import com.celzero.bravedns.wireguard.Config
import com.celzero.bravedns.wireguard.Peer
import com.celzero.bravedns.wireguard.WgHopManager
import com.celzero.bravedns.wireguard.WgInterface
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.RouterStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object WireguardManager : KoinComponent {

    private val db: WgConfigFilesRepository by inject()
    private val applicationContext: Context by inject()
    private val appConfig: AppConfig by inject()
    private val persistentState: PersistentState by inject()

    const val WG_UPTIME_THRESHOLD = 5 * DateUtils.SECOND_IN_MILLIS

    // contains db values of wg configs (db stores path of the config file). Replaced as a whole,
    // never changed in place: connections are judged while a VPN is being changed, and must find
    // it either as it was or as it will be. One that is missing for a moment lets them outside.
    @Volatile
    private var mappings: List<WgConfigFilesImmutable> = emptyList()
    private val mappingsLock = Any()

    /** Changes the entry of [id] in one step; the new entry, or null when there is none. */
    private fun change(id: Int, how: (WgConfigFilesImmutable) -> WgConfigFilesImmutable): WgConfigFilesImmutable? =
        synchronized(mappingsLock) {
            val old = mappings.find { it.id == id } ?: return null
            val new = how(old)
            mappings = mappings.map { if (it.id == id) new else it }
            new
        }

    private val settling = Mutex()

    // one at a time: when the app starts, two may want to load, and the later one must not put
    // back what was changed after the first
    private val loading = Mutex()

    /**
     * Brings the database and the tunnel in line with how the VPNs [ids] are set now. One call at
     * a time and always from the latest state: a slow "off" must not undo the "on" after it.
     */
    private suspend fun settle(ids: Collection<Int>) = settling.withLock {
        val now = mappings
        val (on, off) = now.filter { it.id in ids }.partition { it.isActive }
        (on + off).forEach { db.update(WgConfigFiles.fromImmutable(it)) }
        if (now.any { it.isActive }) {
            appConfig.addProxy(AppConfig.ProxyType.WIREGUARD, AppConfig.ProxyProvider.WIREGUARD)
        } else {
            appConfig.removeProxy(AppConfig.ProxyType.WIREGUARD, AppConfig.ProxyProvider.WIREGUARD)
        }
        // first those that others go through
        on.map { ID_WG_BASE + it.id }.sortedByDescending { WgHopManager.isAlreadyHop(it) }.forEach { VpnController.addWireGuardProxy(it) }
        off.forEach { VpnController.removeWireGuardProxy(it.id) }
    }

    /** Changes the entry of [id] in memory and in the database; the new one, or null when there is none. */
    private suspend fun edit(id: Int, how: (WgConfigFilesImmutable) -> WgConfigFilesImmutable): WgConfigFilesImmutable? =
        settling.withLock { change(id, how)?.also { db.update(WgConfigFiles.fromImmutable(it)) } }

    /** The same after VPNs changed from the first to the second of each pair. */
    private fun closeOldRoads(changed: List<Pair<WgConfigFilesImmutable, WgConfigFilesImmutable>>) {
        fun WgConfigFilesImmutable.takesRest() = isActive && (isCatchAll || oneWireGuard)
        // which vpn takes the rest, and whether the others count at all while it does
        val restMoves = changed.any { (old, new) ->
            old.takesRest() != new.takesRest() || (old.isActive && old.oneWireGuard) != (new.isActive && new.oneWireGuard)
        }
        if (restMoves) VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, "wg-rest-moves")
        // what went outside while the vpn was off or down would otherwise go on doing so
        else closeOldRoadsTo(changed.filter { (old, new) -> new.isActive && (!old.isActive || (new.isLockdown && !old.isLockdown)) }.map { it.second })
    }

    /** Connections keep the road they began on; those that should now use [started] begin anew. */
    private fun closeOldRoadsTo(started: List<WgConfigFilesImmutable>) {
        if (started.any { it.isCatchAll || it.oneWireGuard }) {
            VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, "wg-started")
            return
        }
        started.flatMap { ProxyManager.getUidsForProxy(ID_WG_BASE + it.id) }.distinct()
            .forEach { VpnController.closeConnectionsIfNeeded(it, "wg-started") }
    }

    // contains parsed wg configs
    private val configs: CopyOnWriteArraySet<Config> = CopyOnWriteArraySet()

    // retrieve last added config id
    private var lastAddedConfigId = 0


    private val RETRY_READING_SEC = longArrayOf(5, 20, 60, 300)

    // invalid config id
    const val INVALID_CONF_ID = -1

    // what wireguard puts around each packet, the size a vpn has if it names none, and an end for vpns that run in a circle
    private const val WG_HEADER = 80
    private const val USUAL_MTU = 1420
    private const val MOST_HOPS = 8

    const val WARP_NAME = "WARP"

    const val SEC_WARP_NAME = "SEC_WARP"

    init {
        io {
            try {
                load(forceRefresh = false)
            } catch (e: Exception) {
                Logger.w(LOG_TAG_PROXY, "err loading wg configs during init: ${e.message}")
            }
        }
    }

    suspend fun load(forceRefresh: Boolean): Int = withContext(Dispatchers.IO) { loading.withLock { loadLocked(forceRefresh) } }

    private suspend fun loadLocked(forceRefresh: Boolean): Int {
        WgHopManager.load(forceRefresh)
        if (!forceRefresh && configs.isNotEmpty()) {
            readUnreadable()
            return configs.size
        }
        // go through all files in the wireguard directory and load them
        // increment the id by 1, as the first config id is 0
        lastAddedConfigId = db.getLastAddedConfigId()
        val m = settling.withLock {
            db.getWgConfigs().map { it.toImmutable() }.also { synchronized(mappingsLock) { mappings = it } }
        }
        m.forEach { readConfig(it) }
        if (unreadable().isNotEmpty()) retryUnreadable()
        // Recovery path above (and any other non-disableConfig deactivation) can leave the
        // persisted wireguard flag on with no config actually active; sync it to reality
        // so the proxy card and related UI do not report a WireGuard that is not running.
        if (mappings.none { it.isActive } && appConfig.isWireGuardEnabled()) {
            Logger.w(LOG_TAG_PROXY, "no active wg configs but wireguard enabled; resetting wg flag")
            appConfig.removeProxy(AppConfig.ProxyType.WIREGUARD, AppConfig.ProxyProvider.WIREGUARD)
        } else if (mappings.any { it.isActive } && !persistentState.wireguardEnabled) {
            appConfig.addProxy(AppConfig.ProxyType.WIREGUARD, AppConfig.ProxyProvider.WIREGUARD)
        }
        return configs.size
    }

    private suspend fun readConfig(m: WgConfigFilesImmutable) {
        val file = File(m.configPath)
        val bytes = try {
            WireguardConfigFileManager.read(file)
        } catch (e: IOException) {
            Logger.e(LOG_TAG_PROXY, "wg config missing or undecryptable: ${m.configPath}", e)
            // Whoever waits for this VPN goes on waiting: switched off, it would let their
            // traffic outside. A file that is there may be readable later, see retryUnreadable
            val awaited = m.isLockdown || m.oneWireGuard
            if (m.isActive && !awaited && !file.exists()) {
                edit(m.id) { it.copy(isActive = false) }
                VpnController.removeWireGuardProxy(m.id)
            }
            return
        }
        val config = try {
            Config.parse(ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            Logger.e(LOG_TAG_PROXY, "Config parse failure for wg config: ${m.configPath}", e)
            return
        }
        // deleted in the meantime, or read by another call
        if (getConfigFilesById(m.id) == null || configs.any { it.getId() == m.id }) return
        configs.add(
            Config.Builder().setId(m.id).setName(m.name).setInterface(config.getInterface()).addPeers(config.getPeers()).build()
        )
        WireguardConfigFileManager.sealIfPlain(file)
    }

    private fun unreadable(): List<WgConfigFilesImmutable> =
        mappings.filter { m -> configs.none { it.getId() == m.id } && File(m.configPath).exists() }

    /** Tries those VPNs again whose file could not be read, and starts the ones that are on. */
    private suspend fun readUnreadable() {
        val missing = unreadable()
        missing.forEach { readConfig(it) }
        val started = missing.mapNotNull { m -> getConfigFilesById(m.id) }
            .filter { m -> m.isActive && configs.any { it.getId() == m.id } }
        if (started.isEmpty()) return
        settle(started.map { it.id })
        closeOldRoadsTo(started)
    }

    private val retrying = AtomicBoolean(false)

    // the keystore that opens the files can take a while after a restart of the phone
    private fun retryUnreadable() {
        if (!retrying.compareAndSet(false, true)) return
        io {
            try {
                for (wait in RETRY_READING_SEC) {
                    delay(TimeUnit.SECONDS.toMillis(wait))
                    readUnreadable()
                    if (unreadable().isEmpty()) break
                }
            } finally {
                retrying.set(false)
            }
        }
    }

    // remove this post v055o,  sometimes the db update does not delete the entry, so adding this
    // as precaution.
    suspend fun deleteResidueWgs() {
        val wgs = db.getWarpSecWarpConfig()
        if (wgs.isEmpty()) {
            Logger.i(LOG_TAG_PROXY, "no residue wg configs to delete")
            return
        }
        wgs.forEach {
            if (it.name == SEC_WARP_NAME || it.name == WARP_NAME) {
                Logger.i(LOG_TAG_PROXY, "deleting residue wg config: ${it.id}, ${it.name}")
                deleteConfig(it.id)
            }
        }
    }

    private fun clearLoadedConfigs() {
        configs.clear()
        synchronized(mappingsLock) { mappings = emptyList() }
    }

    fun getConfigById(id: Int): Config? {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "getConfigById: wg not found: $id, ${configs.size}")
        }
        return config
    }

    fun getConfigFilesById(id: Int): WgConfigFilesImmutable? {
        val config = mappings.find { it.id == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "getConfigFilesById: wg not found: $id, ${configs.size}")
        }
        return config
    }

    fun isAnyWgActive(): Boolean {
        return mappings.any { it.isActive }
    }

    fun isAdvancedWgActive(): Boolean {
        return mappings.any { it.isActive && !it.oneWireGuard }
    }

    fun getAllMappings(): List<WgConfigFilesImmutable> {
        return mappings.toList()
    }

    /** The largest packet that fits into every VPN, whether it is on or off. */
    fun smallestMtu(): Int = configs.minOfOrNull { packetSize(it, MOST_HOPS) } ?: Int.MAX_VALUE

    /** What a VPN sends through another one has to fit into the packets of that one, with its own header around it. */
    private fun packetSize(vpn: Config, hops: Int): Int {
        val own = vpn.getInterface()?.mtu?.orElse(null)?.takeIf { it > 0 } ?: Int.MAX_VALUE
        val hop = WgHopManager.hopOf(vpn.getId())?.takeIf { hops > 0 }?.let { id -> configs.find { it.getId() == id } } ?: return own
        return minOf(own, minOf(packetSize(hop, hops - 1), USUAL_MTU) - WG_HEADER)
    }

    fun getNumberOfMappings(): Int {
        return mappings.size
    }

    fun getActiveWgCount() = mappings.count { it.isActive }

    fun getActiveConfigs(): List<Config> {
        val m = mappings.filter { it.isActive }
        val l = mutableListOf<Config>()
        m.forEach {
            val config = configs.find { it1 -> it1.getId() == it.id }
            if (config != null) {
                l.add(config)
            }
        }
        return l
    }

    fun isConfigActive(configId: String): Boolean {
        try {
            val id = configId.split(ID_WG_BASE).last().toIntOrNull() ?: return false
            val mapping = mappings.find { it.id == id }
            if (mapping != null) {
                return mapping.isActive
            }
            return false
        } catch (e: Exception) {
            Logger.w(LOG_TAG_PROXY, "err while checking active config: ${e.message}")
        }
        return false
    }

    /** Switches a VPN on; returns once the tunnel knows it. */
    suspend fun enableConfig(unmapped: WgConfigFilesImmutable): Unit = uninterrupted {
        if (configs.none { it.getId() == unmapped.id }) {
            Logger.w(LOG_TAG_PROXY, "enableConfig: wg not found, id: ${unmapped.id}, ${configs.size}")
            return@uninterrupted
        }
        var wasActive = false
        val new = change(unmapped.id) {
            wasActive = it.isActive
            it.copy(isActive = true, oneWireGuard = it.isActive && it.oneWireGuard)
        }
        if (new == null) {
            Logger.e(LOG_TAG_PROXY, "enableConfig: wg not found, id: ${unmapped.id}, ${mappings.size}")
            return@uninterrupted
        }
        settle(listOf(new.id))
        forgetLastOne()
        if (!wasActive) closeOldRoadsTo(listOf(new))
        Logger.i(LOG_TAG_PROXY, "enable wg config: ${new.id}, ${new.name}")
    }

    /**
     * Switches a VPN on that another one goes through, unless it is on. Does not wait: it is
     * called while the tunnel adds that other one, which holds up all other changes.
     */
    /** Whether a VPN that runs through another one waits for that one. Takes effect at once. */
    fun setWaitForHop(on: Boolean) {
        persistentState.waitForHop = on
        io {
            WgHopManager.getMaps().map { it.src }.distinct()
                .filter { src -> mappings.any { it.isActive && ID_WG_BASE + it.id == src } }
                .forEach { VpnController.addWireGuardProxy(it, force = true) }
        }
    }

    fun enableHop(id: Int) {
        val hop = getConfigFilesById(id) ?: return
        if (!hop.isActive) io { enableConfig(hop) }
    }

    fun canEnableProxy(): Boolean {
        return appConfig.canEnableProxy()
    }

    /** Whether [id] can run next to the active VPNs, not counting [leaving], which are about to stop. */
    fun canEnableProxy(id: Int, leaving: Set<Int> = emptySet()): Boolean {
        if (!canEnableProxy()) return false

        val config = getConfigById(id) ?: return false
        val wgInterface = config.getInterface()
        val peers = config.getPeers()

        try {
            val privateKey = wgInterface?.getKeyPair()?.getPrivateKey()?.base64()
            val peerKeys = peers?.map { it.getPublicKey().base64() }?.toSet() ?: emptySet()

            val duplicate = getActiveConfigs().any { active ->
                if (active.getId() == id || active.getId() in leaving) return@any false
                val activePrivateKey =
                    active.getInterface()?.getKeyPair()?.getPrivateKey()?.base64()
                val privateKeyMatches = privateKey != null && activePrivateKey == privateKey
                val activePeerKeys =
                    active.getPeers()?.map { it.getPublicKey().base64() }?.toSet() ?: emptySet()
                val peerKeyMatches = peerKeys.any { it in activePeerKeys }
                privateKeyMatches && peerKeyMatches
            }
            if (duplicate) {
                Logger.i(
                    LOG_TAG_PROXY,
                    "cannot enable wg: keys overlap with an active config, id: $id"
                )
                return false
            }
        } catch (e: Exception) {
            Logger.e(LOG_TAG_PROXY, "canEnableProxy: err while comparing keys, id: $id", e)
            return false
        }
        return true
    }

    fun isValidConfig(id: Int): Boolean {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "canEnableConfig: wg not found, id: ${id}, ${configs.size}")
            return false
        }
        return true
    }

    fun isAnyOtherOneWgEnabled(id: Int): Boolean {
        return mappings.any { it.oneWireGuard && it.isActive && it.id != id }
    }

    /**
     * Makes [id] the one VPN that takes everything, in the place of any other that does. Both
     * change in the same step: in between, connections would find no VPN and go outside.
     */
    suspend fun switchOneWireGuard(id: Int): Boolean = uninterrupted {
        if (configs.none { it.getId() == id }) return@uninterrupted false
        val changed = synchronized(mappingsLock) {
            val old = mappings
            if (old.none { it.id == id }) return@uninterrupted false
            mappings = old.map {
                when {
                    // a VPN that starts is held to be a full one until the tunnel says otherwise
                    it.id == id -> it.copy(isActive = true, oneWireGuard = true, isSplitProxy = it.isActive && it.isSplitProxy)
                    it.oneWireGuard -> it.copy(isActive = false, oneWireGuard = false)
                    else -> it
                }
            }
            mappings - old.toSet()
        }
        settle(changed.map { it.id } + id)
        closeOldRoadsTo(changed.filter { it.isActive })
        Logger.i(LOG_TAG_PROXY, "one-wg is now $id; stopped: ${changed.filter { !it.isActive }.map { it.id }}")
        true
    }

    fun canDisableConfig(map: WgConfigFilesImmutable): Boolean {
        return when {
            map.isCatchAll -> false // cannot disable catch-all
            WgHopManager.isWgEitherHopOrSrc(map.id) -> false // cannot disable hop/via
            else -> true // safe to disable
        }
    }

    fun canDisableAllActiveConfigs(): Boolean {
        mappings.forEach {
            if (it.isActive && it.isCatchAll) {
                return false
            }
        }
        return true
    }

    fun getConfigName(id: Int): String {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "getConfigName: wg not found, id: ${id}, ${configs.size}")
            return ""
        }
        return config.getName()
    }

    /** [forGood]: the one that took everything is a VPN like the others from now on. */
    suspend fun disableAllActiveConfigs(forGood: Boolean = false) {
        mappings.filter { it.isActive }.forEach { disableConfig(it) }
        if (forGood) forgetLastOne()
    }

    /**
     * Switches a VPN off; returns once the tunnel knows. The one that took everything keeps its
     * mark, so that it takes everything again when it is switched on, see [Roads.toggle].
     */
    suspend fun disableConfig(unmapped: WgConfigFilesImmutable): Unit = uninterrupted {
        val new = change(unmapped.id) { it.copy(isActive = false) }
        if (new == null) {
            Logger.e(LOG_TAG_PROXY, "disableConfig: wg not found, id: ${unmapped.id}, ${mappings.size}")
            return@uninterrupted
        }
        settle(listOf(new.id))
        Logger.i(LOG_TAG_PROXY, "disable wg config: ${new.id}, ${new.name}")
    }

    /** Once VPNs run in another way, the one that took everything before and is off is a VPN like the others. */
    private suspend fun forgetLastOne() =
        mappings.filter { !it.isActive && it.oneWireGuard }.forEach { last ->
            edit(last.id) { if (it.isActive) it else it.copy(oneWireGuard = false) }
        }

    // pair - first: proxyId, second - can proceed for next check
    private fun canUseConfig(
        idStr: String,
        type: String,
        usesMobileNw: Boolean,
        isWifiActive: Boolean,
        hasActiveNetwork: Boolean,
        ssid: String
    ): Boolean {
        if (idStr.isEmpty()) {
            return false
        }
        val id = convertStringIdToId(idStr)
        val config = if (id == INVALID_CONF_ID) null else mappings.find { it.id == id }

        if (config == null) {
            Logger.debug(LOG_TAG_PROXY) { "config null($idStr) no need to proceed, return empty" }
            return false
        }

        val lockdown = config.isLockdown

        if (lockdown && isEligibleForNetwork(id, usesMobileNw, isWifiActive, hasActiveNetwork, ssid, config.useOnlyOnMetered, config.ssidEnabled, config.ssids)) {
            Logger.debug(LOG_TAG_PROXY) { "lockdown wg for $type => return $idStr" }
            return true // no need to proceed further for lockdown
        }

        // check if the config is active and if it can be used on this network
        if (config.isActive && isEligibleForNetwork(id, usesMobileNw, isWifiActive, hasActiveNetwork, ssid, config.useOnlyOnMetered, config.ssidEnabled, config.ssids)) {
            Logger.debug(LOG_TAG_PROXY) { "active wg for $type => add $idStr" }
            return true
        }

        Logger.debug(LOG_TAG_PROXY) { "wg for $type not active or not eligible nw, return empty, for id: $idStr, usesMtrdNw: $usesMobileNw" }
        return false
    }

    fun isAnyProxyLockdown(proxies: List<String>): Boolean {
        var lockdown = false
        proxies.forEach { it ->
            val confId = convertStringIdToId(it)
            val conf = mappings.find { it.id == confId }
            lockdown = conf?.isLockdown ?: false
            if (lockdown) return true
        }

        return lockdown
    }

    /** Whether the user counts on some VPN to block what cannot go through it. */
    fun isAnyLockdownActive(): Boolean =
        mappings.any { it.isActive && (it.isLockdown || (it.oneWireGuard && !it.isSplitProxy)) }

    /** Whether an app has a VPN of its own that it waits for, also while that VPN is off. */
    fun anyAppWaits(): Boolean = mappings.any { it.isLockdown && ProxyManager.isAnyAppSelected(ID_WG_BASE + it.id) }

    fun isOneWgSplitProxy(id: Int): Boolean {
        return mappings.find { it.id == id }?.isSplitProxy ?: false
    }

    private fun isLockdownConfig(idStr: String): Boolean {
        val confId = convertStringIdToId(idStr)
        val conf = mappings.find { it.id == confId }
        return conf?.isLockdown ?: false
    }

    // no need to check for app excluded from proxy here, expected to call this fn after that
    suspend fun getAllPossibleConfigIdsForApp(
        uid: Int,
        ip: String,
        port: Int,
        domain: String,
        usesMobileNw: Boolean,
        ssid: String,
        default: String,
        isWifiActive: Boolean = !usesMobileNw,
        hasActiveNetwork: Boolean = true,
        // tunnels the user excluded for the address being connected to
        avoid: Set<String> = emptySet()
    ): List<String> {
        val proxyIds: MutableList<String> = mutableListOf()

        val one = mappings.find { it.oneWireGuard && it.isActive }
        if (one != null) {
            val id = one.id
            if (ID_WG_BASE + id in avoid) {
                return if (default.isEmpty()) emptyList() else listOf(default)
            }

            proxyIds.add(ID_WG_BASE + id)
            // add default only when this is a split proxy.
            // The reason why this check is in place is, if the proxy is not split
            // proxy but adding default without this check can cause ip leaks if the proxy is
            // not up and running.
            // now split proxy is calculated on every proxyAdded/updated callback
            if (one.isSplitProxy && default.isNotEmpty()) proxyIds.add(default)
            Logger.debug(LOG_TAG_PROXY) { "one-wg enabled, return $proxyIds" }
            return proxyIds
        }

        // collect all proxy-ids for this uid and keep only WireGuard ones (wgX)
        val allProxyIdsForApp = ProxyManager.getProxyIdsForApp(uid)
        val wgProxyIdsForApp = allProxyIdsForApp.filter { isWgProxyId(it) && it !in avoid }

        // app-specific configs may be empty if the app is not configured
        if (wgProxyIdsForApp.isNotEmpty()) {
            for (pid in wgProxyIdsForApp) {
                val canUse = canUseConfig(pid, "app($uid)", usesMobileNw, isWifiActive, hasActiveNetwork, ssid)
                if (canUse) {
                    proxyIds.add(pid)
                }
            }
        }

        // if any of the app-specific config is a lockdown config but none of them can be
        // used on this network, then the traffic must be blocked; lockdown overrides the
        // catch-all configs and the default proxy
        if (wgProxyIdsForApp.any { isLockdownConfig(it) } && proxyIds.none { isLockdownConfig(it) }) {
            Logger.debug(LOG_TAG_PROXY) { "lockdown wg for app($uid) not eligible on this nw, return block" }
            return listOf(Backend.Block)
        }

        // if any of the chosen proxy is lockdown, then no need to proceed further
        if (isAnyProxyLockdown(proxyIds)) {
            Logger.debug(LOG_TAG_PROXY) { "lockdown wg for app($uid) => return $proxyIds" }
            return proxyIds
        }

        // once the app-specific config is added, check if any catch-all config is enabled
        // if catch-all config is enabled, then add the config id to the list
        val cac = mappings.filter { it.isActive && it.isCatchAll && (ID_WG_BASE + it.id) !in avoid }
        cac.forEach {
            if (isEligibleForNetwork(it.id, usesMobileNw, isWifiActive, hasActiveNetwork, ssid, it.useOnlyOnMetered, it.ssidEnabled, it.ssids) &&
                !proxyIds.contains(ID_WG_BASE + it.id)
            ) {
                proxyIds.add(ID_WG_BASE + it.id)
                Logger.debug(LOG_TAG_PROXY) { "catch-all config is active: ${it.id}, ${it.name} => add ${ID_WG_BASE + it.id}" }
            }
        }

        if (proxyIds.isEmpty()) {
            Logger.debug(LOG_TAG_PROXY) { "no proxy ids found for $uid, $ip, $port, $domain; returning $default" }
            return if (default.isEmpty()) emptyList() else listOf(default)
        }

        // see if any id is part of lockdown, if so, then return the list, cac's can have lockdown
        val isAnyIdLockdown = proxyIds.any { id ->
            val confId = convertStringIdToId(id)
            val conf = mappings.find { it.id == confId }
            conf?.isLockdown ?: false
        }

        // add the default proxy to the end, will not be true for any id is set to lockdown
        if (default.isNotEmpty() && !isAnyIdLockdown) proxyIds.add(default)

        // the proxyIds list will contain the ip-app specific, domain-app specific, app specific,
        // universal ip, universal domain, catch-all and default configs in the order of priority
        // the go-tun will check the routing based on the order of the list
        Logger.debug(LOG_TAG_PROXY) { "returning proxy ids for $uid, $ip, $port, $domain: $proxyIds" }
        return proxyIds
    }

    /** Whether traffic can be handed to this tunnel now: switched on, and allowed on this network. */
    fun isUsable(
        proxyId: String,
        usesMobileNw: Boolean,
        ssid: String,
        isWifiActive: Boolean = !usesMobileNw,
        hasActiveNetwork: Boolean = true
    ): Boolean {
        val config = mappings.find { it.id == convertStringIdToId(proxyId) } ?: return false
        return config.isActive &&
            canUseConfig(proxyId, "address", usesMobileNw, isWifiActive, hasActiveNetwork, ssid)
    }

    /** Whether any VPN is only for certain networks; without one, nobody needs to know the network. */
    fun dependsOnNetwork(): Boolean =
        !persistentState.wgTaskerAutomationEnabled && mappings.any { it.useOnlyOnMetered || it.ssidEnabled }

    fun isWgProxyId(pid: String): Boolean {
        if (!pid.startsWith(ID_WG_BASE, ignoreCase = true)) return false
        val suffix = pid.removePrefix(ID_WG_BASE)
        return suffix.isNotEmpty() && suffix.toIntOrNull() != null
    }


    private fun isEligibleForNetwork(
        id: Int,
        usesMobileNw: Boolean,
        isWifiActive: Boolean,
        hasActiveNetwork: Boolean,
        ssid: String,
        mobileOnlySetting: Boolean,
        ssidEnabled: Boolean,
        configuredSsids: String? = null
    ): Boolean {
        if (persistentState.wgTaskerAutomationEnabled) return true
        if (!mobileOnlySetting && !ssidEnabled) return true

        val ssids =
            configuredSsids
                ?: mappings.find { it.id == id }?.ssids
                ?: run {
                    Logger.e(LOG_TAG_PROXY, "isEligibleForNetwork: wg not found, id: $id, ${mappings.size}")
                    return mobileOnlySetting && usesMobileNw
                }

        return ProxyAutomationEvaluator.evaluate(
            mobileOnly = mobileOnlySetting,
            isMobileActive = usesMobileNw,
            ssidBased = ssidEnabled,
            isWifiActive = isWifiActive,
            hasActiveNetwork = hasActiveNetwork,
            configuredSsids = ssids,
            ssid = ssid,
            matchesSsidList = ::matchesSsidList
        ).canResume
    }

    private fun matchesWildcard(pattern: String, text: String): Boolean {
        if (text.contains(pattern, ignoreCase = true)) return true
        // * is any sequence of characters, ? any single one, and everything else is itself: names
        // of networks hold brackets and plus signs too
        var p = 0
        var t = 0
        var star = -1
        var from = 0
        while (t < text.length) {
            when {
                p < pattern.length && pattern[p] == '*' -> { star = p++; from = t }
                p < pattern.length && (pattern[p] == '?' || pattern[p].equals(text[t], ignoreCase = true)) -> { p++; t++ }
                star >= 0 -> { p = star + 1; t = ++from }
                else -> return false
            }
        }
        while (p < pattern.length && pattern[p] == '*') p++
        return p == pattern.length
    }

    fun matchesSsidList(ssidList: String, ssid: String): Boolean {
        val ssidItems = SsidItem.parseStorageList(ssidList)
        if (ssidItems.isEmpty()) { // treat empty as match all
            return true
        }

        // An unknown name is none of those listed: no reason to use a VPN that is meant for certain
        // networks, and no reason to leave one that is meant for all but certain networks.
        if (ssid.isEmpty()) {
            return ssidItems.none { it.type.isEqual }
        }

        // Separate EQUAL items from NOT_EQUAL items
        val equalItems = ssidItems.filter { it.type.isEqual }
        val notEqualItems = ssidItems.filter { !it.type.isEqual }

        // Check NOT_EQUAL items first - if any match, return false
        val notEqualMatch = notEqualItems.any { ssidItem ->
            when {
                ssidItem.type.isExact -> {
                    ssidItem.name.equals(ssid, ignoreCase = true)
                }
                else -> { // wildcard
                    matchesWildcard(ssidItem.name, ssid)
                }
            }
        }

        if (notEqualMatch) {
            return false
        }

        // If there are only NOT_EQUAL items and none matched, return true
        if (equalItems.isEmpty() && notEqualItems.isNotEmpty()) {
            return true
        }

        // Check EQUAL items (exact or wildcard)
        return equalItems.any { ssidItem ->
            when {
                ssidItem.type.isExact -> {
                    ssidItem.name.equals(ssid, ignoreCase = true)
                }
                else -> { // wildcard
                    matchesWildcard(ssidItem.name, ssid)
                }
            }
        }
    }

    private fun convertStringIdToId(id: String): Int {
        return try {
            val configId = id.substring(ID_WG_BASE.length)
            configId.toIntOrNull() ?: INVALID_CONF_ID
        } catch (_: Exception) {
            Logger.i(LOG_TAG_PROXY, "err converting string id to int: $id")
            INVALID_CONF_ID
        }
    }

    suspend fun addConfig(config: Config?, name: String = ""): Config? {
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "err adding config")
            return null
        }
        val cfg = addNew { id ->
            Config.Builder()
                .setId(id)
                .setName(name.ifEmpty { "${Backend.WG}$id" })
                .setInterface(config.getInterface())
                .addPeers(config.getPeers())
                .build()
        }
        Logger.debug(LOG_TAG_PROXY) { "config added: ${cfg.getId()}, ${cfg.getName()}" }
        return config
    }

    /**
     * Adds a VPN with a number that no other has. That is known only when all have been read, and
     * the app may still be doing that: without the wait, a new VPN could take the place of another.
     */
    private suspend fun addNew(vpn: (Int) -> Config): Config = withContext(Dispatchers.IO) {
        loading.withLock {
            loadLocked(forceRefresh = false)
            lastAddedConfigId += 1
            vpn(lastAddedConfigId).also { writeConfigAndUpdateDb(it) }
        }
    }

    suspend fun addOrUpdateInterface(
        configId: Int,
        configName: String,
        wgInterface: WgInterface
    ): Config? {
        return if (configId <= 0) {
            addInterface(configName, wgInterface)
        } else {
            updateInterface(configId, configName, wgInterface)
        }
    }

    private suspend fun addInterface(configName: String, wgInterface: WgInterface): Config {
        val cfg = addNew { id -> Config.Builder().setId(id).setName(configName.ifEmpty { "wg$id" }).setInterface(wgInterface).build() }
        Logger.debug(LOG_TAG_PROXY) { "interface added for config: ${cfg.getId()}, ${cfg.getName()}" }
        return cfg
    }

    private suspend fun updateInterface(
        configId: Int,
        configName: String,
        wgInterface: WgInterface
    ): Config? {
        val cfg: Config
        // update the interface for the config
        val config = configs.find { it.getId() == configId }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "updateInterface: wg not found, id: $configId, ${configs.size}")
            return null
        }
        cfg =
            Config.Builder()
                .setId(config.getId())
                .setName(configName)
                .setInterface(wgInterface)
                .addPeers(config.getPeers())
                .build()
        Logger.i(LOG_TAG_PROXY, "updating interface for config: $configId, ${config.getName()}")
        val cfgId = ID_WG_BASE + configId
        if (configName != config.getName()) {
            ProxyManager.updateProxyNameForProxyId(cfgId, configName)
        }
        writeConfigAndUpdateDb(cfg)
        return cfg
    }

    private fun getConfigFileName(id: Int): String {
        return "wg$id.conf"
    }

    suspend fun deleteConfig(id: Int): Unit = uninterrupted {
        val cf = mappings.find { it.id == id }
        Logger.i(LOG_TAG_PROXY, "deleteConfig start: $id, ${cf?.name}, ${cf?.configPath}")

        // delete the config file
        val config = configs.find { it.getId() == id }
        if (cf?.isActive == true) {
            Logger.e(LOG_TAG_PROXY, "wg config is active for id: $id")
            disableConfig(cf)
        }

        WireguardConfigFileManager.delete(File(getConfigFilePath(), getConfigFileName(id)))
        // delete the config from the database
        db.deleteConfig(id)
        val proxyId = ID_WG_BASE + id
        ProxyManager.removeProxyId(proxyId)
        AddressRoutes.onTunnelDeleted(proxyId)
        synchronized(mappingsLock) { mappings = mappings.filter { it.id != id } }
        if (config != null) configs.remove(config)
        WgHopManager.handleWgDelete(id)
    }

    suspend fun deleteAllConfigs() {
        val allIds = configs.map { it.getId() }
        allIds.forEach { id ->
            deleteConfig(id)
        }
        appConfig.removeProxy(AppConfig.ProxyType.WIREGUARD, AppConfig.ProxyProvider.WIREGUARD)
    }

    suspend fun updateLockdownConfig(id: Int, isLockdown: Boolean): Unit = uninterrupted {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "updateLockdownConfig: wg not found, id: $id, ${configs.size}")
            return@uninterrupted
        }
        Logger.i(LOG_TAG_PROXY, "updating lockdown for config: $id, ${config.getName()}")
        val m = edit(id) { it.copy(isLockdown = isLockdown) } ?: return@uninterrupted
        if (m.isActive) {
            VpnController.addWireGuardProxy(id = ID_WG_BASE + config.getId())
            VpnController.notifyConnectionMonitor()
            // what was let out while the vpn was down must not stay outside
            if (isLockdown) closeOldRoadsTo(listOf(m))
        }
    }

    /** How a VPN is used. [catchAll]: also by apps without a road of their own. */
    data class Use(val active: Boolean, val catchAll: Boolean, val lockdown: Boolean)

    /** Sets how one VPN is used, see [setUses]. */
    suspend fun setUse(id: Int, active: Boolean, catchAll: Boolean, lockdown: Boolean) =
        setUses(mapOf(id to Use(active, catchAll, lockdown)))

    /**
     * Sets how VPNs are used, and returns once the tunnel knows. They leave the mode in which a
     * single VPN takes everything whatever else is set; [Use.catchAll] does the same.
     *
     * All of them change in the same step, and one that starts is in the tunnel before anything is
     * sent to it: when one VPN takes over from another, no connection finds neither of them.
     */
    suspend fun setUses(uses: Map<Int, Use>): Unit = uninterrupted {
        fun WgConfigFilesImmutable.used(): WgConfigFilesImmutable {
            val use = uses[id] ?: return this
            // one whose file cannot be read can only be switched off
            if (use.active && configs.none { it.getId() == id }) return this
            return copy(isActive = use.active, isCatchAll = use.catchAll, isLockdown = use.lockdown, oneWireGuard = false)
        }

        val starting = mappings.filter { !it.isActive && it.used().isActive }
        if (starting.isNotEmpty()) {
            settling.withLock { starting.forEach { VpnController.addWireGuardProxy(ID_WG_BASE + it.id) } }
        }
        val changed = synchronized(mappingsLock) {
            val old = mappings
            mappings = old.map { it.used() }
            old.zip(mappings).filter { (before, after) -> before != after }
        }
        if (changed.isEmpty()) return@uninterrupted
        settle(changed.map { it.second.id })
        if (starting.isNotEmpty()) forgetLastOne()
        closeOldRoads(changed)
        changed.forEach { (_, it) -> Logger.i(LOG_TAG_PROXY, "use of wg ${it.id}: active? ${it.isActive}, catch-all? ${it.isCatchAll}, lockdown? ${it.isLockdown}") }
        VpnController.notifyConnectionMonitor()
    }

    suspend fun updateCatchAllConfig(id: Int, isEnabled: Boolean): Unit = uninterrupted {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "updateCatchAllConfig: wg not found, id: $id, ${configs.size}")
            return@uninterrupted
        }
        Logger.i(LOG_TAG_PROXY, "updating catch all for config: $id, ${config.getName()}")
        var wasActive = false
        val new = edit(id) {
            wasActive = it.isActive
            it.copy(isCatchAll = isEnabled, oneWireGuard = false)
        } ?: return@uninterrupted
        when {
            // connections of all apps may have to change over, to this vpn or away from it
            wasActive -> VpnController.closeConnectionsIfNeeded(UID_EVERYBODY, "wg-catch-all")
            // a vpn that takes all apps has to be on
            isEnabled -> enableConfig(new)
        }
    }

    suspend fun updateUseOnMobileNetworkConfig(id: Int, useMobileNw: Boolean): Unit = uninterrupted {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "update useMobileNw: wg not found, id: $id, ${configs.size}")
            return@uninterrupted
        }
        Logger.i(LOG_TAG_PROXY, "updating useMobileNw as $useMobileNw for config: $id, ${config.getName()}")
        val m = edit(id) { it.copy(useOnlyOnMetered = useMobileNw) } ?: return@uninterrupted
        if (m.isActive) {
            VpnController.addWireGuardProxy(id = ID_WG_BASE + id)
            // Refresh proxies to immediately pause/resume based on new mobile-only setting and current network
            VpnController.refreshOrPauseOrResumeOrReAddProxies("wg:mobileOnly")
        }
    }

    suspend fun updateSplitProxyInfo(wgId: String, isSplitProxy: Boolean) {
        val id = convertStringIdToId(wgId)
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "update split proxy: wg not found, id: $id, ${configs.size}")
            return
        }

        // no need to update the database, maintain this only in mappings as the data is
        // calculated from firestack, required during request (flow) processing
        change(id) { it.copy(isSplitProxy = isSplitProxy) }
    }

    suspend fun updateSsidEnabled(id: Int, ssidEnabled: Boolean): Unit = uninterrupted {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "update ssid: wg not found, id: $id, ${configs.size}")
            return@uninterrupted
        }
        val m = mappings.find { it.id == id } ?: return@uninterrupted
        // this can be disabled/enabled multiple times, based on the user permission so check
        // before updating
        if (m.ssidEnabled == ssidEnabled) {
            Logger.i(LOG_TAG_PROXY, "ssidEnabled is already $ssidEnabled for config: $id, ${config.getName()}")
            return@uninterrupted
        }

        edit(id) { it.copy(ssidEnabled = ssidEnabled) }
        Logger.i(LOG_TAG_PROXY, "updated ssidEnabled as $ssidEnabled for config: $id, ${config.getName()}")
        if (m.isActive) {
            // trigger connection monitor to update the SSID info
            if (ssidEnabled) VpnController.notifyConnectionMonitor(enforcePolicyChange = true)
            VpnController.addWireGuardProxy(id = ID_WG_BASE + id)
            // Refresh proxies to immediately pause/resume based on new ssid setting and current network
            VpnController.refreshOrPauseOrResumeOrReAddProxies("wg:ssidEnabled")
        }
    }

    suspend fun updateSsids(id: Int, ssids: String): Unit = uninterrupted {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "update ssids: wg not found, id: $id, ${configs.size}")
            return@uninterrupted
        }
        Logger.i(LOG_TAG_PROXY, "updating ssids for config: $id, ${config.getName()}")
        val m = edit(id) { it.copy(ssids = ssids) } ?: return@uninterrupted
        if (m.isActive) {
            VpnController.addWireGuardProxy(id = ID_WG_BASE + id)
            // Refresh proxies to immediately pause/resume based on new ssid setting and current network
            VpnController.refreshOrPauseOrResumeOrReAddProxies("wg:ssids")
        }
    }

    /** Adds [peer], in the place of [old] if given: in two steps, the VPN would have no server in between. */
    suspend fun addPeer(id: Int, peer: Peer, old: Peer? = null) = changePeers(id) { all -> all.filterNot { it == old } + peer }

    suspend fun deletePeer(id: Int, peer: Peer) = changePeers(id) { all -> all.filterNot { it == peer } }

    private suspend fun changePeers(id: Int, how: (List<Peer>) -> List<Peer>) {
        val config = configs.find { it.getId() == id }
        if (config == null) {
            Logger.e(LOG_TAG_PROXY, "changePeers: wg not found, id: $id, ${configs.size}")
            return
        }
        val peers = how(config.getPeers().orEmpty())
        Logger.i(LOG_TAG_PROXY, "changing peers of config: $id, ${config.getName()}, ${peers.size}")
        writeConfigAndUpdateDb(
            Config.Builder().setId(id).setName(config.getName()).setInterface(config.getInterface()).addPeers(peers).build()
        )
    }

    /** Writes a changed config in the place of the one with its id; if that is on, it connects anew. */
    suspend fun replaceConfig(cfg: Config) {
        if (configs.none { it.getId() == cfg.getId() }) throw IllegalArgumentException("no config ${cfg.getId()}")
        writeConfigAndUpdateDb(cfg)
    }

    private fun addOrUpdateConfig(cfg: Config) {
        val existing = configs.find { it.getId() == cfg.getId() }
        if (existing != null) configs.remove(existing)
        configs.add(cfg)
    }

    private suspend fun writeConfigAndUpdateDb(cfg: Config, serverResponse: String = ""): Unit = uninterrupted {
        val id = cfg.getId()
        val fileName = getConfigFileName(id)
        val path = getConfigFilePath() + fileName
        Logger.i(LOG_TAG_PROXY, "writing wg config to file: $path")
        val isActive = settling.withLock {
            WireguardConfigFileManager.write(applicationContext, cfg.toWgQuickString(), fileName) // may throw
            val row = db.isConfigAdded(id)
            val entry = synchronized(mappingsLock) {
                // how the VPN is set comes from memory, as it may just be changing
                val old = mappings.find { it.id == id } ?: row?.toImmutable() ?: newEntry(id)
                val new = old.copy(name = cfg.getName(), configPath = path, serverResponse = serverResponse)
                mappings = if (mappings.any { it.id == id }) mappings.map { if (it.id == id) new else it } else mappings + new
                WgConfigFiles.fromImmutable(new)
            }
            if (row == null) db.insert(entry) else db.update(entry)
            addOrUpdateConfig(cfg)
            entry.isActive
        }
        if (isActive) VpnController.addWireGuardProxy(id = ID_WG_BASE + id, force = true)
    }

    private fun newEntry(id: Int) =
        WgConfigFilesImmutable(
            id, name = "", configPath = "", serverResponse = "", isActive = false, isCatchAll = false, isLockdown = false,
            oneWireGuard = false, useOnlyOnMetered = false, isDeletable = true, ssidEnabled = false, ssids = "", isSplitProxy = false
        )

    data class WgStats(val routerStats: RouterStats?, val mtu: Long?, val ip4: Boolean?, val ip6: Boolean?, val addr: String?)
    suspend fun stats(): String {
        val sb = StringBuilder()
        mappings.filter { it.isActive }.forEach {
            val id = ID_WG_BASE + it.id
            val stats = VpnController.getWireGuardStats(id)
            val routerStats = stats?.routerStats
            sb.append("   id: ${it.id}, name: ${it.name}\n")
            sb.append("   always-on? ${it.isCatchAll}\n")
            sb.append("   lockdown? ${it.isLockdown}\n")
            sb.append("   mobile-only? ${it.useOnlyOnMetered}\n")
            sb.append("   ssid-only? ${it.ssidEnabled}")
            if (it.ssidEnabled) {
                sb.append(", ssids: ${it.ssids}")
            }
            sb.append("\n")
            sb.append("   ifaddr: ${routerStats?.addrs}").append("\n")
            sb.append("   mtu: ${stats?.mtu}\n")
            sb.append("   status: ${routerStats?.status}\n")
            sb.append("   status-reason: ${routerStats?.statusReason}\n")
            sb.append("   ip4: ${stats?.ip4}\n")
            sb.append("   ip6: ${stats?.ip6}\n")
            sb.append("   rx: ${routerStats?.rx}\n")
            sb.append("   tx: ${routerStats?.tx}\n")
            sb.append("   lastRx: ${getRelativeTimeSpan(routerStats?.lastRx)}\n")
            sb.append("   lastTx: ${getRelativeTimeSpan(routerStats?.lastTx)}\n")
            sb.append("   lastGoodRx: ${getRelativeTimeSpan(routerStats?.lastGoodRx)}\n")
            sb.append("   lastGoodTx: ${getRelativeTimeSpan(routerStats?.lastGoodTx)}\n")
            sb.append("   lastRxErr: ${routerStats?.lastRxErr}\n")
            sb.append("   lastTxErr: ${routerStats?.lastTxErr}\n")
            sb.append("   lastOk: ${getRelativeTimeSpan(routerStats?.lastOK)}\n")
            sb.append("   lastOpen: ${getRelativeTimeSpan(routerStats?.lastOpen)}\n")
            sb.append("   hdl: ${routerStats?.hdl}\n")
            sb.append("   since: ${getRelativeTimeSpan(routerStats?.since)}\n")
            sb.append("   addr: ${stats?.addr ?: "N/A"}\n")
            sb.append("   errRx: ${routerStats?.errRx}\n")
            sb.append("   errTx: ${routerStats?.errTx}\n")
            sb.append("   extra: ${routerStats?.extra}\n")
        }
        if (sb.isEmpty()) {
            sb.append("   N/A\n")
        }
        val s = sb.toString()
        Logger.debug(LOG_TAG_PROXY) { "wg stats: $s" }
        return sb.toString()
    }

    private fun getConfigFilePath(): String {
        return applicationContext.filesDir.absolutePath +
                File.separator +
                WIREGUARD_FOLDER_NAME +
                File.separator
    }

    fun getPeers(id: Int): MutableList<Peer> {
        return configs.find { it.getId() == id }?.getPeers()?.toMutableList() ?: mutableListOf()
    }

    suspend fun restoreProcessRetrieveWireGuardConfigs() {
        val count = db.getWgConfigs().size
        Logger.i(LOG_TAG_PROXY, "restoreProcessRetrieveWireGuardConfigs: db wg entries count: $count")
        clearLoadedConfigs()
        performRestore()
        val loadedCount = load(forceRefresh = true)
        Logger.i(LOG_TAG_PROXY, "restoreProcessRetrieveWireGuardConfigs: completed, loaded $loadedCount configs")
    }

    suspend fun performRestore() {
        try {
            // during restore process, plain text wg configs are present in the temp dir
            // move the files to the wireguard directory and load the configs
            val tempDir = File(applicationContext.filesDir, TEMP_WG_DIR)
            val dbconfs = db.getWgConfigs()

            val tempFiles = tempDir.listFiles()?.filter { it.name.endsWith(".conf") } ?: emptyList()
            Logger.i(
                LOG_TAG_PROXY,
                "performRestore: temp dir .conf files: ${tempFiles.size} (${tempFiles.joinToString { it.name }}), db size: ${dbconfs.size}"
            )

            if (tempFiles.isEmpty() && dbconfs.isEmpty()) {
                Logger.i(LOG_TAG_PROXY, "performRestore: no temp files and no db entries, nothing to restore")
                return
            }

            if (tempFiles.isEmpty()) {
                Logger.w(LOG_TAG_PROXY, "performRestore: db has ${dbconfs.size} entries but no temp .conf files found, cannot restore")
                return
            }

            if (dbconfs.isEmpty()) {
                Logger.w(
                    LOG_TAG_PROXY,
                    "performRestore: ${tempFiles.size} temp .conf files found but db has 0 entries. Files cannot be restored without db metadata. Preserving temp files for manual recovery."
                )
                return
            }

            val restoredIds = mutableSetOf<Int>()
            val unmatchedFiles = mutableListOf<String>()

            dbconfs.forEach { c ->
                // for each database entry, corresponding file with $id.conf is present in the temp dir
                // move the file to the wireguard directory with the name available in the database
                val file = File(tempDir, "${c.id}.conf")
                if (file.exists()) {
                    Logger.i(LOG_TAG_PROXY, "performRestore: file exists: ${file.absolutePath} (${file.length()} bytes), proceed restore for config ${c.id}/${c.name}")
                } else {
                    Logger.w(LOG_TAG_PROXY, "performRestore: no matching wg file for db entry ${c.id}/${c.name}, expected: ${file.absolutePath}, deleting config entry")
                    db.deleteConfig(c.id)
                    return@forEach
                }
                // read the contents of the temp file and write it to the wireguard directory
                val bytes = file.readBytes()
                Logger.i(LOG_TAG_PROXY, "performRestore: read ${bytes.size} bytes from ${file.name}")
                // Rebase configPath into the current app's files/wireguard/ directory so restores
                // across Android user IDs, work profiles, or package variants succeed cleanly.
                val targetFileName = File(c.configPath).name.ifBlank { "${c.id}.conf" }
                val targetFile = File(getConfigFilePath(), targetFileName)
                try {
                    WireguardConfigFileManager.write(targetFile, bytes)
                    if (c.configPath != targetFile.absolutePath) {
                        c.configPath = targetFile.absolutePath
                        db.update(c)
                    }
                    restoredIds.add(c.id)
                    Logger.i(LOG_TAG_PROXY, "performRestore: restored wg config: ${c.id}, ${c.name} -> ${targetFile.absolutePath}")
                } catch (e: java.io.IOException) {
                    Logger.e(
                        LOG_TAG_PROXY,
                        "performRestore: I/O failure restoring wg config: ${c.id}, ${c.name}",
                        e
                    )
                }
            }

            // identify files that were not matched to any db entry
            tempFiles.forEach { tf ->
                val id = tf.nameWithoutExtension.toIntOrNull()
                if (id == null || id !in restoredIds) {
                    unmatchedFiles.add(tf.name)
                }
            }

            if (unmatchedFiles.isNotEmpty()) {
                Logger.w(
                    LOG_TAG_PROXY,
                    "performRestore: ${unmatchedFiles.size} temp .conf files unmatched to any db entry: ${unmatchedFiles.joinToString()}. Preserving temp dir for manual recovery."
                )
                // do not delete temp dir, unmatched files may be needed
                return
            }

            Logger.i(LOG_TAG_PROXY, "performRestore: successfully restored ${restoredIds.size} configs, cleaning up temp dir")
            val isResidueDeleted = Utilities.deleteRecursive(tempDir)
            if (isResidueDeleted) {
                Logger.i(LOG_TAG_PROXY, "deleted residue temp wg files: ${tempDir.absolutePath}")
            } else {
                Logger.w(
                    LOG_TAG_PROXY,
                    "failed to delete residue temp wg files: ${tempDir.absolutePath}"
                )
                tempDir.deleteRecursively()
            }
        } catch (e: Exception) {
            Logger.e(LOG_TAG_PROXY, "performRestore: err restoring wg configs, ${e.message}", e)
        }
    }

    fun oneWireGuardEnabled(): Boolean {
        return mappings.any { it.oneWireGuard && it.isActive }
    }

    fun getActiveSsidEnabledConfigs(): List<WgConfigFilesImmutable> {
        return mappings.filter { it.ssidEnabled && it.isActive }
    }

    fun getOneWireGuardProxyId(): Int? {
        return mappings.find { it.oneWireGuard && it.isActive }?.id
    }

    fun getActiveCatchAllConfig(): List<WgConfigFilesImmutable> {
        return mappings.filter { it.isActive && it.isCatchAll }
    }

    private fun io(f: suspend () -> Unit) {
        CoroutineScope(Dispatchers.IO).launch { f() }
    }
}
