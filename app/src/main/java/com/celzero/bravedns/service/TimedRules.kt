/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_DNS
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.celzero.bravedns.util.uninterrupted
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Websites that one app may reach for a while, and what held for them before. */
object TimedRules : KoinComponent {
    /** [before]: the status of the rule that this one replaced, or null if there was none. */
    data class Timed(val domain: String, val uid: Int, val until: Long, val before: Int?)

    private const val WORK = "timed_rules"
    private val persistentState by inject<PersistentState>()
    private val context by inject<Context>()
    private val changes = Mutex()

    // one after the other, and to the end: half of it would be a rule that nobody takes back
    private suspend fun change(what: suspend () -> Unit) = uninterrupted { changes.withLock { what() } }

    fun current(now: Long = System.currentTimeMillis()): List<Timed> =
        read(persistentState.timedRules).filter { it.until > now }.sortedBy { it.until }

    suspend fun allow(domain: String, uid: Int, forMs: Long) = change { let(listOf(domain), uid, forMs) }

    /** Of [had] and [now], only [now] may be reached from here on. */
    suspend fun swap(uid: Int, had: List<String>, now: List<String>, forMs: Long) = change {
        val over = had.toSet() - now.toSet()
        if (over.isNotEmpty()) finish { it.uid == uid && it.domain in over }
        if (now.isNotEmpty()) let(now, uid, forMs)
    }

    private suspend fun let(domains: List<String>, uid: Int, forMs: Long) {
        val all = read(persistentState.timedRules)
        val until = System.currentTimeMillis() + forMs
        val new = domains.map { domain ->
            val old = all.find { it.domain == domain && it.uid == uid }
            Timed(domain, uid, until, if (old != null) old.before else DomainRulesManager.getObj(uid, domain)?.status)
        }
        // written down first: a rule that outlives its hour is worse than an hour without a rule
        val next = all.filterNot { it.uid == uid && it.domain in domains } + new
        persistentState.timedRules = write(next)
        domains.forEach { DomainRulesManager.changeStatus(it, uid, "", DomainRulesManager.DomainType.DOMAIN, DomainRulesManager.Status.TRUST) }
        VpnController.closeConnectionsIfNeeded(uid, "timed-allow")
        VpnController.refreshNotification()
        schedule(next)
    }

    /** Ends one exception now. */
    suspend fun end(t: Timed) = change { finish { it.domain == t.domain && it.uid == t.uid } }

    /** Takes back what has run out. */
    suspend fun sweep(now: Long = System.currentTimeMillis()) = change { finish { it.until <= now } }

    /** The backup may be from another day or phone, where no timer was set. */
    suspend fun afterRestore() {
        DomainRulesManager.ensureLoaded()
        sweep()
    }

    private suspend fun finish(over: (Timed) -> Boolean) {
        val (done, left) = read(persistentState.timedRules).partition(over)
        done.forEach { t ->
            val rule = DomainRulesManager.getObj(t.uid, t.domain)
            // a rule that was changed meanwhile is the choice that counts now
            if (rule == null || rule.status != DomainRulesManager.Status.TRUST.id) return@forEach
            if (t.before == null && rule.proxyId.isEmpty()) {
                DomainRulesManager.deleteDomain(rule)
            } else {
                val status = DomainRulesManager.Status.getStatus(t.before ?: DomainRulesManager.Status.NONE.id)
                DomainRulesManager.changeStatus(t.domain, t.uid, rule.ips, DomainRulesManager.DomainType.getType(rule.type), status)
            }
            VpnController.closeConnectionsIfNeeded(t.uid, "timed-allow-over")
        }
        if (done.isNotEmpty()) {
            persistentState.timedRules = write(left)
            VpnController.refreshNotification()
        }
        schedule(left)
    }

    private fun schedule(rules: List<Timed>) {
        val work = WorkManager.getInstance(context)
        val next = rules.minOfOrNull { it.until }
        if (next == null) {
            work.cancelUniqueWork(WORK)
            return
        }
        val wait = (next - System.currentTimeMillis()).coerceAtLeast(0L)
        work.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<Worker>().setInitialDelay(wait, TimeUnit.MILLISECONDS).build())
    }

    internal fun read(json: String): List<Timed> {
        if (json.isBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Timed(it.getString("domain"), it.getInt("uid"), it.getLong("until"), if (it.has("before")) it.getInt("before") else null)
            }
        } catch (e: JSONException) {
            Logger.e(LOG_TAG_DNS, "cannot read the timed rules: ${e.message}", e)
            emptyList()
        }
    }

    internal fun write(rules: List<Timed>): String {
        val a = JSONArray()
        rules.forEach { a.put(JSONObject().put("domain", it.domain).put("uid", it.uid).put("until", it.until).putOpt("before", it.before)) }
        return a.toString()
    }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            DomainRulesManager.ensureLoaded()
            sweep()
            return Result.success()
        }
    }
}
