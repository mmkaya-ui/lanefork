// Changed for Lanefork in 2026, see NOTICE.
package com.celzero.bravedns.wireguard

import com.celzero.bravedns.util.uninterrupted
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_PROXY
import com.celzero.bravedns.database.WgHopMap
import com.celzero.bravedns.database.WgHopMapRepository
import com.celzero.bravedns.service.ProxyManager.ID_WG_BASE
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.service.WireguardManager.INVALID_CONF_ID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.CopyOnWriteArrayList

object WgHopManager: KoinComponent {

    private val db: WgHopMapRepository by inject()
    @Volatile private var maps: CopyOnWriteArrayList<WgHopMap> = CopyOnWriteArrayList()
    @Volatile private var loaded = false
    private val changing = Mutex() // one change at a time, and none while the maps are read
    private const val TAG = "WgHopMgr"

    /** Done by [WireguardManager] before it knows any wireguard: without its hop, one would reach its server directly. */
    suspend fun load(forceRefresh: Boolean): Int = changing.withLock {
        if (forceRefresh || !loaded) {
            maps = CopyOnWriteArrayList(db.getAllWgs())
            loaded = true
            printMaps()
            Logger.i(LOG_TAG_PROXY, "$TAG load complete: ${maps.size}")
        }
        maps.size
    }

    private suspend fun <T> change(what: suspend () -> T): T = uninterrupted { changing.withLock { what() } }

    private suspend fun add(map: WgHopMap): Pair<Boolean, String> {
        val srcConfig = WireguardManager.getConfigById(toId(map.src))
        val hopConfig = WireguardManager.getConfigById(toId(map.hop))

        if (map.src.isBlank() || map.hop.isBlank()) {
            Logger.e(LOG_TAG_PROXY, "$TAG add: invalid map with empty source and hop")
            return Pair(false, "Invalid map configuration")
        }

        val isAlreadyMapped = maps.any { it.src == map.src && it.hop == map.hop }
        if (isAlreadyMapped) {
            Logger.i(LOG_TAG_PROXY, "$TAG add: already mapped ${map.src} -> ${map.hop}")
            return Pair(false, "Already mapped ${map.src} -> ${map.hop}")
        }

        val canRoute = canRoute(map.src)
        if (!canRoute) {
            Logger.i(LOG_TAG_PROXY, "$TAG add: cannot route ${map.src} -> ${map.hop}")
            return Pair(false, "Can't route ${map.src} -> ${map.hop}")
        }

        if (srcConfig != null && hopConfig != null) {
            Logger.i(LOG_TAG_PROXY, "$TAG add: ${map.src}(${srcConfig.getName()}) -> ${map.hop}(${hopConfig.getName()})")
            val hop = VpnController.createWgHop(map.src, map.hop)
            Logger.i(LOG_TAG_PROXY, "$TAG add: ${map.src} -> ${map.hop}, res: ${hop.first}, ${hop.second}")
            if (hop.first) {
                map.isActive = true
                db.insert(map)
                maps.add(map)
                return Pair(true, hop.second)
            } else {
                return Pair(false, hop.second)
            }
        } else {
            Logger.i(LOG_TAG_PROXY, "$TAG add: invalid config")
            return Pair(false, "Invalid config")
        }
    }

    private suspend fun delete(map: WgHopMap): Pair<Boolean, String> {
        var res = Pair(false, "Map not found")
        val rmv = maps.remove(map)
        if (!rmv) {
            Logger.i(LOG_TAG_PROXY, "$TAG delete: map not found in cache")
            return res
        }
        val deleted = db.deleteBySrcAndHop(map.src, map.hop) > 0
        res = VpnController.removeHop(map.src)
        Logger.i(LOG_TAG_PROXY, "$TAG delete: ${map.src} -> ${map.hop}, res: $res, db? $deleted")
        return res
    }

    suspend fun removeHop(srcId: Int, hopId: Int): Pair<Boolean, String> = change {
        val src = ID_WG_BASE + srcId
        val hop = ID_WG_BASE + hopId
        val map = maps.find { it.src == src && it.hop == hop }
        Logger.v(LOG_TAG_PROXY, "$TAG removeHop: $src, $hop, map: $map")
        if (map != null) delete(map) else Pair(false, "removeHop; Map not found")
    }

    /**
     * Sends [src] through [hop], in the place of the one it goes through now. The engine swaps the
     * two in one step, and the old one stays if that fails: with none, [src] would reach its server
     * directly and show it the real address.
     */
    suspend fun hop(src: Int, hop: Int): Pair<Boolean, String> = change {
        val srcId = ID_WG_BASE + src
        val hopId = ID_WG_BASE + hop
        Logger.d(LOG_TAG_PROXY, "$TAG hop init: $srcId -> $hopId")
        if (srcId == hopId) return@change Pair(false, "Can't hop to self")
        if (getMap(srcId, hopId) != null) return@change Pair(true, "Already configured")

        val old = getMapBySrc(srcId)
        val res = add(WgHopMap(0, srcId, hopId, true, ""))
        if (res.first) {
            maps.removeAll(old)
            old.forEach { db.deleteBySrcAndHop(it.src, it.hop) }
        }
        res
    }

    suspend fun getHop(src: Int): String {
        val srcId = ID_WG_BASE + src
        return getHop(srcId)
    }

    /** The number of the vpn that [src] runs through. Does not wait for a change in progress. */
    fun hopOf(src: Int): Int? =
        maps.find { it.src == ID_WG_BASE + src && it.isActive }?.hop?.removePrefix(ID_WG_BASE)?.toIntOrNull()

    /** Waits for a change in progress: whoever sets the hop it returns would undo that change. */
    suspend fun getHop(src: String): String =
        if (src.isBlank()) "" else changing.withLock { maps.find { it.src == src && it.isActive }?.hop.orEmpty() }

    suspend fun getHopableWgs(src: Int): List<Config> {
        val srcId = ID_WG_BASE + src
        val possibleHops: MutableSet<Config> = mutableSetOf()
        // add the hop of this src to the list even if it is not active
        val map = maps.find { it.src == srcId }
        if (map != null) {
            val hopConfig = WireguardManager.getConfigById(toId(map.hop))
            if (hopConfig != null) {
                possibleHops.add(hopConfig)
            }
        }
        // get the list of active wgs
        val activeWgs = WireguardManager.getActiveConfigs()
        Logger.d(LOG_TAG_PROXY, "$TAG getHopableWgs activeWgs: $activeWgs")
        // remove the wireguards which are part of other hops
        val filteredWgs = activeWgs.filter { wg ->
            val wgId = wg.getId()
            val isHop = maps.any { toId(it.src) == wgId }
            !isHop
        }
        Logger.d(LOG_TAG_PROXY, "$TAG getHopableWgs filteredWgs: $filteredWgs")
        possibleHops.addAll(filteredWgs.filter { wg ->
            wg.getId() != toId(srcId) && canRoute(srcId)
        })
        Logger.i(LOG_TAG_PROXY, "$TAG getHopableWgs possibleHops: ${possibleHops.map { it.getName() }}")
        return possibleHops.toList() // return the immutable list
    }

    fun isAlreadyHop(id: String): Boolean {
        return maps.any { it.hop == id }
    }

    fun getMaps(): List<WgHopMap> {
        return maps
    }

    fun getMap(src: String, hop: String): WgHopMap? {
        return maps.find { it.src == src && it.hop == hop }
    }

    fun getAllHop(): List<String> {
        // get all the hop from the maps
        return maps.map { it.hop }
    }

    fun getMapBySrc(src: String): List<WgHopMap> {
        return maps.filter { it.src == src }
    }

    fun getMapByHop(hop: String): List<WgHopMap> {
        return maps.filter { it.hop == hop }
    }

    suspend fun handleWgDelete(id: Int): Unit = change {
        val idStr = ID_WG_BASE + id
        // those that go through another one, and those that go through this one
        (getMapBySrc(idStr) + getMapByHop(idStr)).forEach { map ->
            Logger.i(LOG_TAG_PROXY, "$TAG handleWgDelete: deleting map $map")
            delete(map)
        }
    }

    fun isWgEitherHopOrSrc(id: Int): Boolean {
        val idStr = ID_WG_BASE + id
        val srcMap = getMapBySrc(idStr)
        val hopMap = getMapByHop(idStr)
        return srcMap.isNotEmpty() || hopMap.isNotEmpty()
    }

    fun canRoute(src: String): Boolean {
        // if the src is hop for any other map, then it can't route
        val srcMap = getMapBySrc(src)
        val can = srcMap.none { it.hop == src }
        // or if the src is already part of any other map as src
        val hopMap = getMapByHop(src)
        val can2 = hopMap.none { it.src == src && it.isActive }
        Logger.d(LOG_TAG_PROXY, "$TAG canRoute($src) srcMap: $srcMap, can: $can, hopMap: $hopMap, can2: $can2")
        return can && can2
    }

    private fun toId(id: String): Int {
        return try {
            val configId = id.substring(ID_WG_BASE.length)
            configId.toIntOrNull() ?: INVALID_CONF_ID
        } catch (e: Exception) {
            Logger.i(LOG_TAG_PROXY, "$TAG err converting string id to int: $id, ${e.message}")
            INVALID_CONF_ID
        }
    }

    fun printMaps() {
        Logger.v(LOG_TAG_PROXY, "$TAG printMaps: $maps")
    }
}
