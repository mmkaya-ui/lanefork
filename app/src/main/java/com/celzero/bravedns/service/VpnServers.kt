/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.content.Context
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_PROXY
import com.celzero.bravedns.wireguard.Config
import com.celzero.bravedns.wireguard.Peer
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.WgKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Changes the server of a VPN. Some services take a customer's WireGuard key on all of their servers,
 * and publish the list of these: one file from the service is then enough for every place it has.
 * The list is asked for without the key, the account or anything else about the user.
 */
object VpnServers : KoinComponent {
    /**
     * [list]: where the service itself publishes its servers. [domain]: what the names of its servers end with.
     * [port]: the usual one. [title] is also the one of VpnProvider.
     */
    enum class Service(val title: String, internal val list: String, private val domain: String, internal val port: Int) {
        SURFSHARK("Surfshark", "https://api.surfshark.com/v4/server/clusters/generic", ".prod.surfshark.com", 51820),
        MULLVAD("Mullvad", "https://api.mullvad.net/www/relays/wireguard/", ".relays.mullvad.net", 51820),
        NORD("NordVPN", "https://api.nordvpn.com/v1/servers/countries", ".nordvpn.com", 51820),
        IVPN("IVPN", "https://api.ivpn.net/v4/servers/stats", ".wg.ivpn.net", 2049),
        WINDSCRIBE("Windscribe", "https://assets.windscribe.com/serverlist/mob-v2/1/1", ".whiskergalaxy.com", 443),
        AIR("AirVPN", "https://airvpn.org/api/status/", ".vpn.airdns.org", 1637);

        /** Names of the service itself, so that a list that was tampered with cannot lead elsewhere. */
        internal fun owns(host: String): Boolean = host.endsWith(domain) && LABEL.matches(host.removeSuffix(domain))
    }

    /** [host] is a name or an address. [name] is what the service calls it, such as "nl-ams". */
    data class Server(val host: String, val key: String, val name: String, /** percent */ val load: Int? = null)

    /** A city. [ask]: the service names a server only when asked about this place; [servers] is empty then. */
    data class Place(val city: String, val country: String, val servers: List<Server>, val count: Int = servers.size, val ask: Int? = null) {
        val id: String get() = "$country/$city"
        val load: Int? get() = servers.mapNotNull { it.load }.minOrNull()

        /** The least busy one; where the service does not say, any, so that not everyone ends up on the first. */
        internal fun best(): Server? = servers.filter { it.load != null }.minByOrNull { it.load!! } ?: servers.randomOrNull()
    }

    private const val TIMEOUT_MS = 15_000
    private const val MAX_BYTES = 4 * 1024 * 1024
    private val FRESH_MS = TimeUnit.MINUTES.toMillis(15)
    private val LABEL = Regex("[a-z0-9-]{2,40}")
    private val KEY = Regex("[A-Za-z0-9+/]{43}=")
    private val IPV4 = Regex("(25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}")

    // AirVPN has one key for all of its servers, and its list does not repeat it
    private const val AIR_KEY = "PyLCXAQT8KkM4T+dUsOQfn+Ub3pGxfGlxkIApuig+hk="
    private const val NORD_BEST = "https://api.nordvpn.com/v1/servers/recommendations?limit=1" +
        "&filters%5Bservers_technologies%5D%5Bidentifier%5D=wireguard_udp&filters%5Bservers_groups%5D%5Bidentifier%5D=legacy_standard" +
        "&filters%5Bcountry_city_id%5D="

    private val context by inject<Context>()

    /** The service that [config] is from, or null when its server cannot be changed here. */
    fun serviceOf(config: Config?): Service? {
        val host = hostOf(config) ?: return null
        val own = config?.getInterface()
        return Service.entries.firstOrNull { it.owns(host) }
            // files that have an address in the place of a name are known by what else is in them
            ?: serviceOf(keyOf(config), own?.getAddresses().orEmpty().map { it.toString() }, own?.dnsServers.orEmpty().mapNotNull { it.hostAddress })
    }

    internal fun serviceOf(key: String?, addresses: List<String>, dns: List<String>): Service? {
        fun has(start: String) = addresses.any { it.lowercase().startsWith(start) }
        return when {
            key == AIR_KEY -> Service.AIR
            has("fc00:bbbb:bbbb:") -> Service.MULLVAD
            addresses.any { MULLVAD_ADDRESS.containsMatchIn(it) } && dns.any { it == "10.64.0.1" || it.startsWith("100.64.0.") } -> Service.MULLVAD
            has("fd00:4956:504e:") -> Service.IVPN
            has("10.5.0.2/") && dns.any { it.startsWith("103.86.9") } -> Service.NORD
            else -> null
        }
    }

    // 10.64.0.0/10
    private val MULLVAD_ADDRESS = Regex("^10\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.")

    fun hostOf(config: Config?): String? =
        config?.getPeers()?.singleOrNull()?.getEndpoint()?.orElse(null)?.substringBeforeLast(':')?.lowercase()

    private fun keyOf(config: Config?): String? = config?.getPeers()?.singleOrNull()?.getPublicKey()?.base64()

    /** Where the VPN is now, if the service's list has its server. */
    fun placeOf(config: Config?, places: List<Place>): Place? {
        val host = hostOf(config) ?: return null
        val key = keyOf(config).takeIf { it != AIR_KEY }
        return places.firstOrNull { p -> p.servers.any { it.host == host } } ?: places.firstOrNull { p -> p.servers.any { it.key == key } }
    }

    /** The places of a service, or null when neither it nor an older copy has them. */
    suspend fun load(service: Service): List<Place>? = withContext(Dispatchers.IO) {
        val kept = File(context.cacheDir, "servers_${service.name.lowercase()}.json")
        if (System.currentTimeMillis() - kept.lastModified() !in 0..FRESH_MS) {
            try {
                val text = download(service.list)
                if (read(service, text).isNotEmpty()) kept.writeText(text)
            } catch (e: IOException) {
                Logger.w(LOG_TAG_PROXY, "servers of ${service.title}: ${e.message}")
            }
        }
        try {
            read(service, kept.readText()).ifEmpty { null }
        } catch (_: IOException) {
            null
        }
    }

    @Throws(IOException::class)
    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", "server-list")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("answered ${conn.responseCode}")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val part = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(part)
                    if (n < 0) break
                    out.write(part, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("list is too long")
                }
            }
            return out.toString("UTF-8")
        } finally {
            conn.disconnect()
        }
    }

    // the lists

    internal fun read(service: Service, json: String): List<Place> =
        try {
            when (service) {
                Service.SURFSHARK -> gather(rows(JSONArray(json)).mapNotNull(::surfshark))
                Service.MULLVAD -> gather(rows(JSONArray(json)).mapNotNull(::mullvad))
                Service.NORD -> nordPlaces(JSONArray(json))
                Service.IVPN -> gather(rows(JSONObject(json).getJSONArray("servers")).mapNotNull(::ivpn))
                Service.WINDSCRIBE -> gather(rows(JSONObject(json).getJSONArray("data")).flatMap(::windscribe))
                Service.AIR -> gather(rows(JSONObject(json).getJSONArray("servers")).mapNotNull(::air))
            }.sortedWith(compareBy({ it.country }, { it.city }))
        } catch (e: JSONException) {
            Logger.w(LOG_TAG_PROXY, "servers of ${service.title} cannot be read: ${e.message}")
            emptyList()
        }

    private class Found(val city: String, val country: String, val server: Server)

    private fun rows(a: JSONArray): List<JSONObject> = (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    private fun gather(found: List<Found>): List<Place> =
        found.groupBy { it.country to it.city }.map { (at, all) -> Place(at.second, at.first, all.map { it.server }.distinctBy { it.host }) }

    private fun load(o: JSONObject, name: String): Int? = o.optDouble(name, -1.0).takeIf { it in 0.0..100.0 }?.toInt()

    private fun named(service: Service, host: String, key: String, load: Int?): Server? =
        host.lowercase().takeIf { service.owns(it) && KEY.matches(key) }?.let { Server(it, key, it.substringBefore('.').removeSuffix("-wg"), load) }

    private fun numbered(address: String, key: String, name: String, load: Int?): Server? =
        if (IPV4.matches(address) && KEY.matches(key) && name.isNotBlank()) Server(address, key, name, load) else null

    private fun surfshark(o: JSONObject): Found? =
        named(Service.SURFSHARK, o.optString("connectionName"), o.optString("pubKey"), load(o, "load"))
            ?.let { Found(o.optString("location").ifBlank { it.name }, o.optString("country"), it) }

    private fun mullvad(o: JSONObject): Found? {
        if (!o.optBoolean("active")) return null
        // by address, as in Mullvad's own files: no lookup has to work before the VPN does
        return numbered(o.optString("ipv4_addr_in"), o.optString("pubkey"), o.optString("hostname"), null)
            ?.let { Found(o.optString("city_name"), o.optString("country_name"), it) }
    }

    private fun ivpn(o: JSONObject): Found? {
        if (!o.optBoolean("is_active") || o.optBoolean("in_maintenance")) return null
        return named(Service.IVPN, o.optJSONObject("hostnames")?.optString("wireguard").orEmpty(), o.optString("wg_public_key"), load(o, "load"))
            ?.let { Found(o.optString("city"), o.optString("country"), it) }
    }

    private fun windscribe(region: JSONObject): List<Found> =
        rows(region.optJSONArray("groups") ?: JSONArray()).filter { (it.optJSONArray("nodes")?.length() ?: 0) > 0 }.mapNotNull { g ->
            named(Service.WINDSCRIBE, g.optString("wg_endpoint"), g.optString("wg_pubkey"), load(g, "health"))
                ?.let { Found(g.optString("city"), region.optString("name"), it) }
        }

    private fun air(o: JSONObject): Found? {
        if (o.optString("health") != "ok") return null
        return numbered(o.optString("ip_v4_in1"), AIR_KEY, o.optString("public_name"), load(o, "currentload"))
            ?.let { Found(o.optString("location"), o.optString("country_name"), it) }
    }

    /** NordVPN has thousands of servers. It lists its cities, and names the best server of one when asked. */
    private fun nordPlaces(countries: JSONArray): List<Place> = rows(countries).flatMap { c ->
        rows(c.optJSONArray("cities") ?: JSONArray()).mapNotNull { city ->
            val id = city.optInt("id", -1)
            if (id < 0) null else Place(city.optString("name"), c.optString("name"), emptyList(), city.optInt("serverCount"), id)
        }
    }

    internal fun nordServer(json: String): Server? =
        try {
            rows(JSONArray(json)).firstNotNullOfOrNull { o ->
                val wireguard = rows(o.optJSONArray("technologies") ?: JSONArray()).firstOrNull { it.optString("identifier") == "wireguard_udp" }
                val key = rows(wireguard?.optJSONArray("metadata") ?: JSONArray()).firstOrNull { it.optString("name") == "public_key" }?.optString("value")
                named(Service.NORD, o.optString("hostname"), key.orEmpty(), load(o, "load"))
            }
        } catch (e: JSONException) {
            Logger.w(LOG_TAG_PROXY, "answer of NordVPN cannot be read: ${e.message}")
            null
        }

    // moving

    /** Moves the VPN [id] to [place], one of [places]. Its apps, websites and settings stay as they are. */
    suspend fun use(id: Int, place: Place, places: List<Place>): Boolean = withContext(Dispatchers.IO) {
        val config = WireguardManager.getConfigById(id)
        if (config == null || serviceOf(config) == null) return@withContext false
        try {
            val server = (if (place.ask != null) nordServer(download(NORD_BEST + place.ask)) else place.best()) ?: return@withContext false
            WireguardManager.replaceConfig(moved(config, server, places, Backend.newWgPrivateKeyOf(server.key)))
            true
        } catch (e: Exception) {
            Logger.e(LOG_TAG_PROXY, "cannot move vpn $id to ${place.id}: ${e.message}", e)
            false
        }
    }

    internal fun moved(config: Config, server: Server, places: List<Place>, key: WgKey): Config {
        val old = requireNotNull(config.getPeers()?.singleOrNull())
        val peer = Peer.Builder().addAllowedIps(old.getAllowedIps()).parseEndpoint("${server.host}:${portFor(config, places)}").setPublicKey(key)
        old.persistentKeepalive.ifPresent { peer.setPersistentKeepalive(it) }
        // it belongs to the customer, as the private key does, and not to the server
        old.getPreSharedKey().ifPresent { peer.setPreSharedKey(it) }
        return Config.Builder().setId(config.getId()).setName(nameAfter(config, server, places)).setInterface(config.getInterface())
            .addPeers(listOf(peer.build())).build()
    }

    /** All servers of a service listen on the same ports, except for files that go in at one and out at another. */
    private fun portFor(config: Config, places: List<Place>): Int {
        val usual = serviceOf(config)?.port ?: 51820
        val key = keyOf(config)
        val exit = places.flatMap { it.servers }.singleOrNull { it.key == key }
        if (exit != null && exit.host != hostOf(config)) return usual
        return config.getPeers()?.singleOrNull()?.getEndpoint()?.orElse(null)?.substringAfterLast(':')?.toIntOrNull() ?: usual
    }

    /** A name that says where the server is, as the services' own files do, has to follow. Any other is the user's. */
    private fun nameAfter(config: Config, server: Server, places: List<Place>): String {
        val name = config.getName()
        val given = places.flatMap { p -> p.servers.map { it.name } } + listOfNotNull(hostOf(config)?.substringBefore('.')?.removeSuffix("-wg"))
        val isPlace = given.any { it.length > 2 && name.startsWith(it, ignoreCase = true) && (name.length == it.length || name[it.length] in " _(.") }
        return if (isPlace) server.name else name
    }
}
