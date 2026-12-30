/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import android.content.Context
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.scheduler.WorkScheduler
import com.celzero.bravedns.util.DomainHash
import com.celzero.bravedns.util.Logger
import com.google.common.io.ByteStreams
import com.celzero.bravedns.util.Logger.LOG_TAG_DNS
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Blocks names that are on lists which others publish and look after. The lists are downloaded
 * from their makers; which names an app looks up is only compared on the phone and never sent out.
 *
 * Of most ad lists there is also an "Optimized" version: the entries that catch the most lookups in
 * practice, at most [SHARE] of the list, plus those this phone itself has come across (see [learn]).
 */
object Blocklists : KoinComponent {
    private const val TAG = "Blocklists"
    private const val DIR = "blocklists"
    private const val META = "meta.json"
    private const val SEEN = "seen.bin"
    private const val POPULAR = "blocklists/popular.bin"

    /** An optimized list holds at most this part of the full one, by how many lookups it catches. */
    const val SHARE = 0.20

    private const val MAX_SEEN = 20_000
    private const val MAX_BYTES = 80L * 1024 * 1024
    private const val TIMEOUT_MS = 30_000

    /** A list the user has turned on. [name] and [url] are set for the user's own lists only. */
    data class Choice(val id: String, val optimized: Boolean = false, val name: String = "", val url: String = "")

    enum class Problem { NETWORK, SERVER, EMPTY, TOO_LONG }

    data class ListState(
        val entries: Int = 0, // of the full list
        val used: Int = 0, // of these, the ones the app keeps
        val updatedAt: Long = 0L,
        val busy: Boolean = false,
        val problem: Problem? = null
    )

    data class State(val choices: List<Choice> = emptyList(), val lists: Map<String, ListState> = emptyMap(), val on: Boolean = true)

    private class Active(val label: String, val names: DomainSet)

    private val context by inject<Context>()
    private val persistentState by inject<PersistentState>()
    private val dnsLogRepository by inject<DnsLogRepository>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changes = Mutex()
    private val _state = MutableStateFlow(State())

    @Volatile private var active: Array<Active>? = null

    /** What the screens show. */
    val state: StateFlow<State>
        get() {
            lists()
            return _state.asStateFlow()
        }

    fun enabledCount(): Int = if (persistentState.blocklistsOn) choices().size else 0

    fun blocks(name: String): Boolean = lists().any { it.names.blocks(name) }

    /** The lists that have [name], as "list:group" separated by commas, which is how logs keep them. */
    fun labelsFor(name: String): String = lists().filter { it.names.blocks(name) }.joinToString(",") { it.label }

    private fun lists(): Array<Active> = active ?: synchronized(this) { active ?: load().also { active = it } }

    private fun load(): Array<Active> {
        val on = persistentState.blocklistsOn
        val chosen = choices()
        val meta = readMeta()
        val out = ArrayList<Active>()
        val states = HashMap<String, ListState>()
        for (c in chosen) {
            val set = open(if (c.optimized) optimizedFile(c.id) else fullFile(c.id))
            val old = _state.value.lists[c.id]
            states[c.id] =
                ListState(
                    entries = meta.optJSONObject(c.id)?.optInt("entries") ?: 0,
                    used = set?.size ?: 0,
                    updatedAt = if (set == null) 0L else meta.optJSONObject(c.id)?.optLong("updated") ?: 0L,
                    busy = old?.busy == true,
                    problem = old?.problem
                )
            if (set != null && on) out.add(Active(label(c), set))
        }
        _state.value = State(chosen, states, on)
        return out.toTypedArray()
    }

    /** Forget what is loaded; the next lookup reads the files again. */
    private fun reload() {
        synchronized(this) { active = load() }
    }

    private fun open(file: File): DomainSet? =
        try {
            DomainSet.open(file)
        } catch (e: IOException) {
            Logger.e(LOG_TAG_DNS, "$TAG cannot read ${file.name}: ${e.message}", e)
            null
        }

    // changes

    /** Turns a list on, or changes between the full and the optimized one. Downloads it if needed. */
    fun enable(id: String, optimized: Boolean) {
        val source = BlocklistCatalog.get(id) ?: return
        val choice = Choice(id, optimized && source.ranked)
        change({ list -> list.filter { it.id != id } + choice }) { fetchMissing(choice) }
    }

    fun disable(id: String) = change({ list -> list.filter { it.id != id } }) { removeFiles(id) }

    /** Adds a list of the user's own. False if the address cannot be one. */
    fun addOwn(name: String, url: String): Boolean {
        val address = url.trim()
        if (!BlocklistCatalog.offers(BlocklistGroup.OWN) || !isUsableUrl(address)) return false
        // these two are what separates lists in the logs
        val label = name.trim().replace(',', ' ').replace(':', ' ').ifBlank { URL(address).host }
        val choice = Choice("own_" + java.lang.Long.toHexString(DomainHash.of(address)), name = label, url = address)
        change({ list -> list.filter { it.id != choice.id } + choice }) { fetchMissing(choice) }
        return true
    }

    fun isUsableUrl(url: String): Boolean =
        runCatching { URL(url) }.getOrNull()?.let { it.protocol == "https" && it.host.contains('.') } ?: false

    fun setOn(on: Boolean) {
        persistentState.blocklistsOn = on
        reload()
        reschedule()
    }

    private fun change(edit: (List<Choice>) -> List<Choice>, then: suspend () -> Unit) {
        synchronized(this) {
            persistentState.blocklistChoices = write(edit(choices()))
            active = load()
        }
        reschedule()
        scope.launch { then() }
    }

    private fun reschedule() {
        scope.launch { getKoin().get<WorkScheduler>().scheduleBlocklistJob() }
    }

    fun choices(): List<Choice> = read(persistentState.blocklistChoices)

    internal fun read(json: String): List<Choice> {
        if (json.isBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val id = o.getString("id")
                val url = o.optString("url")
                val source = BlocklistCatalog.get(id)
                when {
                    source != null -> Choice(id, o.optBoolean("optimized") && source.ranked)
                    BlocklistCatalog.offers(BlocklistGroup.OWN) && isUsableUrl(url) && ID.matches(id) -> Choice(id, false, o.optString("name"), url)
                    else -> null // a list that is no longer offered
                }
            }
        } catch (e: org.json.JSONException) {
            Logger.e(LOG_TAG_DNS, "$TAG cannot read the chosen lists: ${e.message}", e)
            emptyList()
        }
    }

    internal fun write(choices: List<Choice>): String {
        val a = JSONArray()
        choices.forEach { c ->
            val o = JSONObject().put("id", c.id).put("optimized", c.optimized)
            if (c.url.isNotEmpty()) o.put("name", c.name).put("url", c.url)
            a.put(o)
        }
        return a.toString()
    }

    // an id becomes part of a file name, and may come from a backup
    private val ID = Regex("own_[0-9a-f]{1,16}")

    private fun label(c: Choice): String {
        val source = BlocklistCatalog.get(c.id) ?: return "${c.name}:${BlocklistGroup.OWN.tag}"
        return "${source.name}${if (c.optimized) " Optimized" else ""}:${source.group.tag}"
    }

    // downloads

    /** Gets the newest version of every list now. */
    fun updateNow() {
        scope.launch { update(olderThanMs = 0L) }
    }

    /** Gets the lists that are missing. A backup only knows which lists were on, not what is on them. */
    fun afterRestore() {
        reschedule()
        scope.launch { update(olderThanMs = Long.MAX_VALUE) }
    }

    /** Gets the lists that are older than that, and those that are missing, as after a restore. */
    suspend fun update(olderThanMs: Long) {
        val now = System.currentTimeMillis()
        choices().forEach { c ->
            val s = lists().let { _state.value.lists[c.id] }
            if (s == null || s.updatedAt == 0L || now - s.updatedAt >= olderThanMs) fetch(c)
        }
    }

    private suspend fun fetchMissing(c: Choice) {
        if (!fullFile(c.id).exists()) {
            fetch(c)
            return
        }
        if (!c.optimized || optimizedFile(c.id).exists()) return
        changes.withLock { optimize(c.id) }
        reload()
    }

    private suspend fun fetch(c: Choice) = changes.withLock {
        // turned off while this was waiting
        if (choices().none { it.id == c.id }) return@withLock
        report(c.id) { it.copy(busy = true, problem = null) }
        val problem =
            try {
                download(c)
                null
            } catch (e: ListProblem) {
                e.problem
            } catch (e: IOException) {
                Logger.w(LOG_TAG_DNS, "$TAG cannot get ${c.id}: ${e.message}", e)
                Problem.NETWORK
            } catch (e: SecurityException) {
                Logger.w(LOG_TAG_DNS, "$TAG not allowed to get ${c.id}: ${e.message}", e)
                Problem.NETWORK
            }
        if (choices().none { it.id == c.id }) deleteFiles(c.id)
        report(c.id) { it.copy(busy = false, problem = problem) }
        reload()
    }

    private class ListProblem(val problem: Problem) : Exception(problem.name)

    private fun download(c: Choice) {
        val url = BlocklistCatalog.get(c.id)?.url ?: c.url
        val meta = readMeta()
        val known = meta.optJSONObject(c.id)
        val full = fullFile(c.id)
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", "blocklist-client")
            // the server then sends the list only if it has changed
            if (full.exists() && known?.optString("url") == url) {
                known.optString("etag").takeIf { it.isNotEmpty() }?.let { conn.setRequestProperty("If-None-Match", it) }
            }
            when (conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> {
                    known?.put("updated", System.currentTimeMillis())
                    writeMeta(meta)
                }
                HttpURLConnection.HTTP_OK -> {
                    val parsed = parse(conn)
                    DomainSet.write(parsed, full)
                    meta.put(
                        c.id,
                        JSONObject()
                            .put("url", url)
                            .put("etag", conn.getHeaderField("ETag").orEmpty())
                            .put("entries", parsed.size)
                            .put("updated", System.currentTimeMillis())
                    )
                    writeMeta(meta)
                    if (c.optimized) optimize(c.id) else optimizedFile(c.id).delete()
                    Logger.i(LOG_TAG_DNS, "$TAG ${c.id}: ${parsed.size} names")
                }
                else -> {
                    Logger.w(LOG_TAG_DNS, "$TAG ${c.id}: server answered ${conn.responseCode}")
                    throw ListProblem(Problem.SERVER)
                }
            }
        } finally {
            conn.disconnect()
        }
        // chosen as optimized after the full list was there
        if (c.optimized && !optimizedFile(c.id).exists()) optimize(c.id)
    }

    private fun parse(conn: HttpURLConnection): DomainSet {
        val parser = BlocklistParser()
        var bytes = 0L
        // the limit also holds for a "line" that never ends
        ByteStreams.limit(conn.inputStream, MAX_BYTES + 1).bufferedReader().useLines { lines ->
            for (line in lines) {
                bytes += line.length + 1
                if (bytes > MAX_BYTES || parser.count >= BlocklistParser.MAX_ENTRIES) throw ListProblem(Problem.TOO_LONG)
                parser.add(line)
            }
        }
        // the sign-in page of a public Wi-Fi, say; the list from before stays in use
        if (parser.count == 0) throw ListProblem(Problem.EMPTY)
        return parser.build()
    }

    // optimized lists

    private fun optimize(id: String) {
        val full = open(fullFile(id)) ?: return
        DomainSet.write(cut(full, popular(), readHashes(File(dir(), SEEN))), optimizedFile(id))
    }

    /** The best-ranked entries of [full], at most [SHARE] of it, and those in [seen]. */
    internal fun cut(full: DomainSet, ranked: LongArray, seen: LongArray): DomainSet {
        val picks = LongArray((full.size * SHARE).toInt() + seen.size)
        val room = picks.size - seen.size
        var n = 0
        for (h in ranked) {
            if (n == room) break
            if (full.hasEntry(h)) picks[n++] = h
        }
        for (h in seen) if (full.hasEntry(h)) picks[n++] = h
        return DomainSet.of(picks.copyOf(n), full.allowedHashes())
    }

    /**
     * Adds to the optimized lists what they missed: names that apps on this phone looked up since
     * [sinceMs] and that the full list has. Uses the DNS log, so it does nothing while that is off.
     */
    suspend fun learn(sinceMs: Long): Int = changes.withLock {
        val optimized = choices().filter { it.optimized }
        if (optimized.isEmpty() || !persistentState.logsEnabled) return@withLock 0
        val names = dnsLogRepository.namesSince(sinceMs)
        val file = File(dir(), SEEN)
        val seen = readHashes(file)
        val found = LinkedHashSet<Long>()
        for (c in optimized) {
            val full = open(fullFile(c.id)) ?: continue
            val cut = open(optimizedFile(c.id)) ?: continue
            found.addAll(missed(names, full, cut))
        }
        found.removeAll(seen.toHashSet())
        if (found.isEmpty()) return@withLock 0
        // the newest first, so that the oldest go once there are too many
        writeHashes(file, (found.toLongArray() + seen).let { if (it.size > MAX_SEEN) it.copyOf(MAX_SEEN) else it })
        optimized.forEach { optimize(it.id) }
        reload()
        found.size
    }

    /** The entries of [full] that block one of [names] while [cut] blocks it not. */
    internal fun missed(names: List<String>, full: DomainSet, cut: DomainSet): Set<Long> {
        val out = HashSet<Long>()
        for (name in names) {
            if (cut.blocks(name) || !full.blocks(name)) continue
            DomainHash.any(name) { h -> full.hasEntry(h).also { if (it) out.add(h) } }
        }
        return out
    }

    private fun popular(): LongArray = context.assets.open(POPULAR).use { toLongs(it.readBytes()) }

    private fun readHashes(file: File): LongArray = if (file.exists()) toLongs(file.readBytes()) else LongArray(0)

    private fun writeHashes(file: File, hashes: LongArray) {
        val b = ByteBuffer.allocate(hashes.size * 8)
        hashes.forEach { b.putLong(it) }
        file.writeBytes(b.array())
    }

    private fun toLongs(bytes: ByteArray): LongArray {
        val b = ByteBuffer.wrap(bytes).asLongBuffer()
        return LongArray(b.remaining()) { b.get(it) }
    }

    // the daily job

    /** Runs once a day while charging on Wi-Fi: learns, and gets new versions if they are due. */
    suspend fun daily() {
        val learned = learn(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2))
        Logger.i(LOG_TAG_DNS, "$TAG daily; learned $learned entries")
        val days = persistentState.blocklistUpdateDays
        // 0: only when the user asks, though lists that are missing are still fetched
        update(if (days <= 0) Long.MAX_VALUE else TimeUnit.DAYS.toMillis(days.toLong()) - TimeUnit.HOURS.toMillis(6))
    }

    // files

    private fun dir() = File(context.filesDir, DIR).apply { mkdirs() }

    private fun fullFile(id: String) = File(dir(), "$id.full")

    private fun optimizedFile(id: String) = File(dir(), "$id.opt")

    private suspend fun removeFiles(id: String) = changes.withLock {
        // turned on again while this was waiting
        if (choices().none { it.id == id }) deleteFiles(id)
    }

    private fun deleteFiles(id: String) {
        fullFile(id).delete()
        optimizedFile(id).delete()
        val meta = readMeta()
        meta.remove(id)
        writeMeta(meta)
    }

    private fun readMeta(): JSONObject {
        val f = File(dir(), META)
        return if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject()) else JSONObject()
    }

    private fun writeMeta(meta: JSONObject) = File(dir(), META).writeText(meta.toString())

    private fun report(id: String, edit: (ListState) -> ListState) = synchronized(this) {
        val s = _state.value
        _state.value = s.copy(lists = s.lists + (id to edit(s.lists[id] ?: ListState())))
    }

    @androidx.annotation.VisibleForTesting
    fun useForTest(vararg lists: Pair<String, DomainSet>) {
        active = lists.map { Active(it.first, it.second) }.toTypedArray()
    }
}
