/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

import java.util.Locale

/**
 * Reads short sentences such as "Netflix through Sweden, my bank never" or "Netflix İsveç'ten
 * gitsin". It works with fixed patterns, on the phone, and never guesses: what it does not
 * understand is given back, and nothing is done before the user has seen the result.
 */
object PlainWords {
    sealed interface What {
        data class App(val app: RoadApp) : What
        data class Site(val names: List<String>, val label: String) : What
    }

    enum class Verb { SEND, BLOCK, ALLOW }

    /** [road]: only for [Verb.SEND]; null puts it with everything else. */
    data class Order(val verb: Verb, val what: What, val road: String? = null)

    data class Reading(val orders: List<Order>, val unclear: List<String>)

    private val OUTSIDE = listOf("never through the vpn", "not through the vpn", "outside the vpn", "outside", "without the vpn", "without vpn", "no vpn", "directly", "direct", "never",
        "vpn dışında", "vpn dışından", "vpnsiz", "vpn'siz", "vpn olmadan", "dışarıdan", "doğrudan", "asla", "hiç")
    private val REST = listOf("with everything else", "with the rest", "like the rest", "geri kalanlarla", "diğerleri gibi")
    private val BLOCK = listOf("block", "stop", "engelle", "durdur", "yasakla")
    private val ALLOW = listOf("unblock", "always allow", "allow", "izin ver", "serbest bırak")
    private val FILLERS = setOf("send", "route", "put", "keep", "let", "always", "go", "goes", "should", "please", "my", "the", "app", "website", "site", "through", "via", "over", "on", "into", "in", "use", "uses", "using",
        "benim", "her", "zaman", "hep", "gitsin", "gönder", "üzerinden", "ile", "kullansın", "uygulaması", "uygulamasını", "sitesi", "sitesini", "olsun", "git", "to", "is", "be", "lütfen")
    private const val MIN_WORD = 3

    fun read(text: String, apps: List<RoadApp>, map: RoadMap): Reading {
        val orders = mutableListOf<Order>()
        val unclear = mutableListOf<String>()
        parts(text).forEach { part ->
            val found = order(part, apps, map)
            if (found.isEmpty()) unclear += part else orders += found
        }
        return Reading(orders.distinct(), unclear)
    }

    private fun parts(text: String) = text.split(Regex("[,;\\n]|\\.(?=\\s|$)")).map { it.trim() }.filter { it.isNotEmpty() }

    private fun order(part: String, apps: List<RoadApp>, map: RoadMap): List<Order> {
        val said = " " + part.lowercase(Locale.ROOT).replace("i̇", "i").replace('’', '\'') + " "
        val vpn = map.vpns.filter { it.name.length >= 2 }.sortedByDescending { it.name.length }.firstOrNull { nameIn(said, plain(it.name)) }
        val (verb, road, rest) = when {
            vpn != null -> Triple(Verb.SEND, vpn.id, cut(said, plain(vpn.name)))
            phrase(said, REST) != null -> Triple(Verb.SEND, null, cut(said, phrase(said, REST)!!))
            phrase(said, ALLOW) != null -> Triple(Verb.ALLOW, null, cut(said, phrase(said, ALLOW)!!))
            phrase(said, BLOCK) != null -> Triple(Verb.BLOCK, null, cut(said, phrase(said, BLOCK)!!))
            phrase(said, OUTSIDE) != null -> Triple(Verb.SEND, Roads.OUTSIDE, cut(said, phrase(said, OUTSIDE)!!))
            else -> return emptyList()
        }
        val names = rest.split(Regex(" and | ve | & |\\+"))
        val whats = names.map { what(it, apps) }
        // half an understanding would do something that nobody asked for
        return if (whats.any { it == null }) emptyList() else whats.map { Order(verb, it!!, road) }
    }

    private fun what(text: String, apps: List<RoadApp>): What? {
        Regex("""[\w-]+(\.[\w-]+)+""").find(text)?.let { m -> Roads.siteOf(m.value)?.let { return What.Site(listOf(it), it) } }
        val words = text.split(' ').map { it.substringBefore('\'') }.filter { it.isNotBlank() && it !in FILLERS }
        val name = words.joinToString(" ")
        if (name.isEmpty()) return null
        apps.firstOrNull { plain(it.name) == name }?.let { return What.App(it) }
        if (name.length < MIN_WORD) return SiteNames.findOwner(name)?.let { What.Site(SiteNames.domainsOf(it), it) }
        // one clear match only: "bank" is no answer when there are two banks
        val app = apps.filter { a -> name.split(' ').all { w -> plain(a.name).split(' ').any { it.startsWith(w) } } }.singleOrNull()
            ?: if (name.startsWith("bank")) apps.filter { SimpleMode.dislikesVpns(it.packageName) && "bank" in it.packageName.lowercase() + plain(it.name) }.singleOrNull() else null
        if (app != null) return What.App(app)
        val owner = SiteNames.findOwner(name) ?: return null
        return What.Site(SiteNames.domainsOf(owner), owner)
    }

    private fun plain(name: String) = name.lowercase(Locale.ROOT).replace("i̇", "i").replace(Regex("\\s+"), " ").trim()

    // a name may carry an ending after an apostrophe, as in "sweden'dan"
    private fun nameIn(said: String, name: String) = Regex("(?<=[\\s])" + Regex.escape(name) + "(?=['\\s])").containsMatchIn(said)

    private fun phrase(said: String, list: List<String>): String? = list.sortedByDescending { it.length }.firstOrNull { nameIn(said, it) }

    private fun cut(said: String, what: String) = said.replaceFirst(Regex("(?<=[\\s])" + Regex.escape(what) + "('\\S*)?(?=\\s)"), " ")
}
