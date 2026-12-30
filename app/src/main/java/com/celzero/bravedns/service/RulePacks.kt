/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.uninterrupted
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Which apps and websites belong together on one line, to give to someone else. A pack never
 * holds keys, addresses of servers or anything else of a VPN: only the name that its line had.
 */
object RulePacks {
    /** [line]: the name of the VPN they were on, or null for outside. */
    data class Group(val line: String?, val apps: List<String>, val sites: List<String>)

    data class Pack(val name: String, val groups: List<Group>) {
        val isEmpty: Boolean get() = groups.all { it.apps.isEmpty() && it.sites.isEmpty() }
    }

    private const val VERSION = 1
    private const val MAX_ITEMS = 500
    const val PREFIX = "lanefork-pack:"

    // what fits into a QR code that a phone still reads from a screen
    const val MAX_QR = 1800

    /** Packs that are there from the start. Their owners' names are in [SiteNames]. */
    val READY: List<Pair<String, List<String>>> = listOf(
        "Netflix" to SiteNames.domainsOf("Netflix"),
        "Disney+" to SiteNames.domainsOf("Disney+"),
        "Prime Video" to SiteNames.domainsOf("Prime Video"),
        "YouTube" to SiteNames.domainsOf("YouTube"),
        "Spotify" to SiteNames.domainsOf("Spotify"),
        "PayPal" to SiteNames.domainsOf("PayPal")
    )

    fun from(map: RoadMap, name: String): Pack =
        Pack(name, map.roads.filter { it.apps.isNotEmpty() || it.sites.isNotEmpty() }.map { r ->
            Group(r.name.takeIf { r.id != Roads.OUTSIDE }, r.apps.map { it.packageName }, r.sites)
        })

    fun write(pack: Pack): String {
        val groups = JSONArray()
        pack.groups.forEach { g ->
            groups.put(JSONObject().putOpt("line", g.line).put("apps", JSONArray(g.apps)).put("sites", JSONArray(g.sites)))
        }
        return PREFIX + JSONObject().put("v", VERSION).put("name", pack.name).put("groups", groups)
    }

    /** Null when [text] is no pack. Names that are no websites are left out. */
    fun read(text: String): Pack? {
        val body = text.trim()
        if (!body.startsWith(PREFIX)) return null
        return try {
            val o = JSONObject(body.removePrefix(PREFIX))
            if (o.getInt("v") > VERSION) return null
            val groups = o.getJSONArray("groups")
            Pack(o.optString("name").take(60), (0 until groups.length()).map { groups.getJSONObject(it) }.map { g ->
                Group(
                    if (g.has("line")) g.getString("line").take(60) else null,
                    strings(g.optJSONArray("apps")).filter { it.matches(Regex("[A-Za-z0-9_.]+")) },
                    strings(g.optJSONArray("sites")).mapNotNull(Roads::siteOf).distinct()
                )
            })
        } catch (_: JSONException) {
            null
        }
    }

    private fun strings(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until minOf(a.length(), MAX_ITEMS)).map { a.optString(it) }.filter { it.isNotEmpty() }

    /** Puts what is in [group] on [road]. Apps that are not installed are left out. */
    suspend fun apply(group: Group, road: String): Boolean = uninterrupted {
        val apps = group.apps.mapNotNull { FirewallManager.getAppInfoByPackage(it)?.uid }.filter { it > 0 }.distinct()
        apps.all { Roads.moveApp(it, road) } && group.sites.all { Roads.moveSite(it, road) }
    }
}
