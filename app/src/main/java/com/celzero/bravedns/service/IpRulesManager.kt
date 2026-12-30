// Changed for Lanefork in 2026, see NOTICE.
/*
 * Copyright 2020 RethinkDNS and its authors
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
import com.celzero.bravedns.util.Logger.LOG_TAG_FIREWALL
import android.content.Context
import androidx.lifecycle.LiveData
import com.celzero.bravedns.R
import com.celzero.bravedns.database.CustomIp
import com.celzero.bravedns.database.CustomIpRepository
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Constants.Companion.UNSPECIFIED_PORT
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.IpTree
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import inet.ipaddr.IPAddress
import inet.ipaddr.IPAddressString
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

object IpRulesManager : KoinComponent {

    private val db by inject<CustomIpRepository>()

    // max size of ip request look-up cache
    private const val CACHE_MAX_SIZE = 10000L

    // separate tries are used internally for ip4 and ip6, if the implementation changes in the
    // future, ensure both cases continue to be handled correctly.
    // built aside and then put in place as a whole when all rules are read again, see load()
    @Volatile private var current: IpTree? = null
    private val treeLock = Any()
    private val iptree: IpTree
        get() = current ?: synchronized(treeLock) { current ?: Backend.newIpTree().also { current = it } }
    private val loadMutex = Mutex()
    private var changes = 0L // guarded by treeLock
    private const val LOAD_ATTEMPTS = 5

    // key-value object for ip look-up
    data class CacheKey(val ipNetPort: String, val uid: Int, val generation: Int)

    // counts the changes, so that results found before one are never used after it
    private val generation = AtomicInteger()

    // stores the response for the look-up request from the BraveVpnService
    // especially useful for storing results of subnetMatch() function as it is expensive
    private val resultsCache: Cache<CacheKey, IpRuleStatus> =
        CacheBuilder.newBuilder().maximumSize(CACHE_MAX_SIZE).build()

    @Volatile private var selectedCCs: Set<String> = emptySet()

    enum class IPRuleType(val id: Int) {
        IPV4(0),
        IPV6(2)
    }

    private const val KV_SEP = ":"
    private const val BULK_CHUNK_SIZE = 2_500
    private const val TEMP_REMAP_UID_BASE = -100_000_000

    enum class IpRuleStatus(val id: Int) {
        NONE(0),
        BLOCK(1),
        TRUST(2),
        BYPASS_UNIVERSAL(3);

        fun isBlocked(): Boolean {
            return this.id == BLOCK.id
        }

        companion object {

            // labels for spinner / toggle ui
            fun getLabel(context: Context): Array<String> {
                return arrayOf(
                    context.getString(R.string.ci_no_rule),
                    context.getString(R.string.ci_block),
                    context.getString(R.string.ci_trust_rule)
                )
            }

            fun getStatus(id: Int?): IpRuleStatus {
                if (id == null) {
                    return NONE
                }

                return when (id) {
                    NONE.id -> NONE
                    BLOCK.id -> BLOCK
                    TRUST.id -> TRUST
                    BYPASS_UNIVERSAL.id -> BYPASS_UNIVERSAL
                    else -> NONE
                }
            }
        }
    }

    private inline fun logv(msg: () -> String) = Logger.verbose(LOG_TAG_FIREWALL, msg)

    /** Every change of [iptree] goes through here, so that a reload at the same time does not miss it. */
    private inline fun change(what: String, f: (IpTree) -> Unit) {
        synchronized(treeLock) {
            changes++
            try {
                f(iptree)
            } catch (e: Exception) {
                Logger.e(LOG_TAG_FIREWALL, "err $what", e)
            }
        }
        forgetResults()
    }

    // an answer that was worked out before a change must not be kept after it, see CacheKey
    private fun forgetResults() {
        generation.incrementAndGet()
        resultsCache.invalidateAll()
    }

    /**
     * Reads all rules again. The new ones are put in place at once when they are complete: with a
     * tree that is emptied first, connections made meanwhile would find neither the rules that
     * block them nor the ones that send them through a vpn.
     */
    suspend fun load(): Long = loadMutex.withLock {
        repeat(LOAD_ATTEMPTS) { attempt ->
            val before = synchronized(treeLock) { changes }
            val tree = Backend.newIpTree()
            val ccs = HashSet<String>()
            db.getIpRules().forEach { addTo(tree, it, ccs) }
            val done = synchronized(treeLock) {
                // a rule was changed meanwhile, and may have been read before that
                if (changes != before && attempt < LOAD_ATTEMPTS - 1) return@synchronized false
                current = tree
                selectedCCs = ccs
                true
            }
            if (!done) return@repeat
            forgetResults()
            val count = runCatching { tree.len() }.getOrDefault(-1L)
            Logger.i(LOG_TAG_FIREWALL, "ip rules loaded, count: $count")
            return count.coerceAtLeast(0)
        }
        0L
    }

    private fun addTo(tree: IpTree, rule: CustomIp, ccs: MutableSet<String>) {
        // rules of uninstalled apps are kept with a negative uid
        if (rule.uid < 0 && rule.uid != Constants.UID_EVERYBODY) return
        val pair = rule.getCustomIpAddress()
        if (pair == null) {
            Logger.w(LOG_TAG_FIREWALL, "invalid ip address for rule: ${rule.ipAddress}")
            return
        }
        val k = normalize(pair.first) ?: return
        val v = treeVal(rule.uid, pair.second, rule.status, rule.proxyId, rule.proxyCC)
        try {
            tree.add(k, v)
            if (rule.proxyCC.isNotEmpty()) ccs.add(rule.proxyCC)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_FIREWALL, "err iptree.add($k, $v)", e)
        }
    }

    fun getAllUniqueCCs(): Set<String> {
        return selectedCCs
    }

    suspend fun getRulesCountByCC(cc: String): Int {
        return db.getRulesCountByCC(cc)
    }

    // Room's DAO returns a new LiveData instance on every call; cache it so
    // observers and value-reads share the same instance.
    private val cachedIpsCountLiveData: LiveData<Int> by lazy { db.getCustomIpsLiveData() }

    fun getCustomIpsLiveData(): LiveData<Int> {
        return cachedIpsCountLiveData
    }

    private fun normalize(ipaddr: IPAddress?): String? {
        if (ipaddr == null) return null
        return treeKey(ipaddr.toNormalizedString())
    }

    /**
     * Never throws: returns the CIDR key for the trie, or null when the input
     * cannot be enforced by the CIDR-only ip trie. treeKey is invoked from the
     * per-connection firewall path (hasRule / getMostSpecificRuleMatch) as well
     * as from rule insertion; the IPAddress library can throw
     * IncompatibleAddressException on malformed or hostile input, which must
     * never propagate into the tunnel's decision loop.
     */
    private fun treeKey(ipstr: String?): String? {
        if (ipstr == null) return null
        return try {
            treeKey0(ipstr)
        } catch (e: Exception) { // IncompatibleAddressException and friends
            Logger.w(LOG_TAG_FIREWALL, "err treeKey('$ipstr'); rule stored but not enforced, ${e.message}", e)
            null
        }
    }

    private fun treeKey0(ipstr: String): String? {
        // "192/8" -> 0.0.0.192/32
        // "192.0.0.0" -> 192.0.0.0/32
        // "*.*" -> 0.0.0.0/0
        // "*.*.*.*" -> 0.0.0.0/0
        // "0/24" -> 0.0.0.0/24
        // "::" -> ::/128
        // "::/1" -> ::/1
        // assignPrefixForSingleBlock: equivalent CIDR address with a prefix length for which the
        // address subnet block matches the range of values in this address.
        // If no such prefix length exists, returns null.
        // Examples:
        // 1.2.3.4 returns 1.2.3.4/32
        // 1.2.*.* returns 1.2.0.0/16
        // 1.2.*.0/24 returns 1.2.0.0/16
        // 1.2.*.4 returns null
        // 1.2.252-255.* returns 1.2.252.0/22
        // 1.2.3.4/x returns the same address
        val pair = hostAddr(ipstr)
        val ipAddr = pair.first
        return if (ipstr.contains("*")) {
            val singleBlock = ipAddr.assignPrefixForSingleBlock()
            if (singleBlock == null) {
                // The wildcard range cannot be expressed as a single CIDR block
                // (e.g. *.255.255.255 varies high-order bits while fixing low-order
                // bits, the opposite of CIDR structure). The rule is preserved in
                // the database (see padAndNormalize) but cannot be matched by the
                // CIDR-only ip trie, so it will not be enforced until edited to a
                // CIDR-able form.
                Logger.w(LOG_TAG_FIREWALL, "wildcard '$ipstr' has no single CIDR block; rule stored but not enforced")
            }
            singleBlock?.toCanonicalString()
        } else {
            // The IPAddress library accepts sequential ranges such as
            // "0.0.6.178-228"; toNormalizedString() would return the range
            // verbatim, which the Go ip trie rejects (it only accepts CIDR
            // notation) and panics across JNI (go.Universe$proxyerror). Convert
            // to a single CIDR block when possible (e.g. "1.2.252-255" =>
            // 1.2.252.0/22); otherwise return null so the rule is stored but not
            // enforced (same as non-CIDR-able wildcards above).
            if (!ipAddr.isMultiple) {
                ipAddr.toNormalizedString()
            } else {
                val singleBlock = try {
                    ipAddr.assignPrefixForSingleBlock()
                } catch (e: Exception) { // IncompatibleAddressException for non-prefix-block ranges
                    Logger.w(LOG_TAG_FIREWALL, "err converting range '$ipstr' to CIDR block", e)
                    null
                }
                if (singleBlock == null) {
                    Logger.w(LOG_TAG_FIREWALL, "ip range '$ipstr' has no single CIDR block; rule stored but not enforced")
                }
                singleBlock?.toCanonicalString()
            }
        }
    }

    private fun treeValLike(uid: Int, port: Int): String {
        // with the separator, as the engine compares how the text begins: without it, whatever is
        // done to the rule for port 80 would also hit the one for port 8080
        return ("$uid$KV_SEP$port$KV_SEP")
    }

    private fun treeValLike(uid: Int): String {
        return ("$uid$KV_SEP")
    }

    private fun treeVal(uid: Int, port: Int, rule: Int, proxyId: String, proxyCC: String): String? {
        return ("$uid$KV_SEP$port$KV_SEP$rule$KV_SEP$proxyId$KV_SEP$proxyCC")
    }

    suspend fun removeIpRule(uid: Int, ipstr: String, port: Int) {
        Logger.i(LOG_TAG_FIREWALL, "ip rule, rmv: $ipstr for uid: $uid")
        if (ipstr.isEmpty()) {
            return
        }

        db.deleteRule(uid, ipstr, port)

        val k = treeKey(ipstr)
        if (!k.isNullOrEmpty()) {
            change("iptree.escLike($k) for uid: $uid") { tree ->
                tree.escLike(k, treeValLike(uid, port))
            }
        }

    }

    private suspend fun updateRule(ci: CustomIp) {
        // ensure modified time is updated for ordering
        ci.modifiedDateTime = System.currentTimeMillis()
        db.update(ci)
        val ipaddr = normalize(ci.getCustomIpAddress()?.first)
        val k = treeKey(ipaddr)
        Logger.i(LOG_TAG_FIREWALL, "ip rule, update: $ipaddr for uid: ${ci.uid}; status: ${ci.status}")

        if (!k.isNullOrEmpty()) {
            change("iptree.add($k) for uid: ${ci.uid}") { tree ->
                // escape old entries and add updated rule using ci.port (not android attr)
                tree.escLike(k, treeValLike(ci.uid, ci.port))
                tree.add(k, treeVal(ci.uid, ci.port, ci.status, ci.proxyId, ci.proxyCC))
            }
        }
    }

    suspend fun updateBypass(c: CustomIp) {
        c.status = IpRuleStatus.BYPASS_UNIVERSAL.id
        return updateRule(c)
    }

    suspend fun updateTrust(c: CustomIp) {
        c.status = IpRuleStatus.TRUST.id
        return updateRule(c)
    }

    suspend fun updateNoRule(c: CustomIp) {
        c.status = IpRuleStatus.NONE.id
        return updateRule(c)
    }

    suspend fun updateBlock(c: CustomIp) {
        c.status = IpRuleStatus.BLOCK.id
        return updateRule(c)
    }

    suspend fun updateProxyId(c: CustomIp, proxyId: String) {
        c.proxyId = proxyId
        return updateRule(c)
    }

    fun hasRule(uid: Int, ipstr: String, port: Int): IpRuleStatus {
        val ck = CacheKey(joinIpNetPort(ipstr, port), uid, generation.get())
        resultsCache.getIfPresent(ck)?.let { return it }

        val res = findRule(uid, treeKey(ipstr), port)
        logv { "ip rule for $uid $ipstr $port => ${res.name}" }
        resultsCache.put(ck, res)
        return res
    }

    private fun findRule(uid: Int, k: String?, port: Int): IpRuleStatus {
        if (k.isNullOrEmpty()) return IpRuleStatus.NONE
        // the usual case: no rule of any kind, neither for the address nor for a range around it
        if (rulesAround(k, treeValLike(uid)).isEmpty()) return IpRuleStatus.NONE
        // the address itself comes before a range, and a rule for the port before one for any port
        val ports = listOf(port, UNSPECIFIED_PORT).distinct()
        ports.forEach { p ->
            pickStatus(rulesFor(k, treeValLike(uid, p)), uid, p).let { if (it != IpRuleStatus.NONE) return it }
        }
        ports.forEach { p ->
            pickStatus(rulesAround(k, treeValLike(uid, p)), uid, p).let { if (it != IpRuleStatus.NONE) return it }
        }
        return IpRuleStatus.NONE
    }

    /** The rule for exactly this address or range, without the ranges around it. */
    fun getMostSpecificRuleMatch(uid: Int, ipstr: String, port: Int = UNSPECIFIED_PORT): IpRuleStatus {
        val k = treeKey(ipstr)
        if (k.isNullOrEmpty()) return IpRuleStatus.NONE
        return pickStatus(rulesFor(k, treeValLike(uid, port)), uid, port)
    }

    // what the tree holds for exactly this address or range
    private fun rulesFor(k: String, like: String): String =
        try {
            iptree.getLike(k, like).orEmpty()
        } catch (e: Exception) {
            Logger.e(LOG_TAG_FIREWALL, "err iptree.getLike($k, $like)", e)
            ""
        }

    // the same, and for every range that contains it, widest first
    private fun rulesAround(k: String, like: String): String =
        try {
            iptree.valuesLike(k, like).orEmpty()
        } catch (e: Exception) {
            Logger.e(LOG_TAG_FIREWALL, "err iptree.valuesLike($k, $like)", e)
            ""
        }

    // the last ones are the most specific (think: 0.0.0.0/0 vs 1.1.1.1/32)
    private fun pickStatus(csv: String, uid: Int, port: Int): IpRuleStatus {
        if (csv.isEmpty()) return IpRuleStatus.NONE
        return csv.split(Backend.Vsep)
            .mapNotNull { convertStringToTreeVal(it) }
            .lastOrNull { it.uid == uid && it.port == port && it.status != IpRuleStatus.NONE }
            ?.status ?: IpRuleStatus.NONE
    }

    /**
     * The [AddressRoute] spec that applies to [ipstr] for exactly this [uid], or "". The
     * narrowest subnet that has a route wins. As with block and trust rules, rules made for
     * the port are looked at before those for any port.
     */
    fun getRoute(uid: Int, ipstr: String, port: Int): String {
        val k = treeKey(ipstr)
        if (k.isNullOrEmpty()) return ""
        return pickRoute(rulesAround(k, treeValLike(uid)), uid, port)
    }

    internal fun pickRoute(csv: String?, uid: Int, port: Int): String {
        if (csv.isNullOrEmpty()) return ""
        val vals =
            csv.split(Backend.Vsep)
                .mapNotNull { convertStringToTreeVal(it) }
                .filter { it.uid == uid && it.proxyId.isNotEmpty() }
                .reversed()
        val rule =
            vals.firstOrNull { it.port == port && port != UNSPECIFIED_PORT }
                ?: vals.firstOrNull { it.port == UNSPECIFIED_PORT }
        return rule?.proxyId.orEmpty()
    }

    /**
     * Sets where [ipstr] goes, creating a rule that neither blocks nor trusts if needed. With a
     * null [route], an existing rule keeps the one it has.
     */
    suspend fun setRoute(uid: Int, ipstr: String, port: Int, route: String?): CustomIp? {
        val existing = db.getCustomIpDetail(uid, ipstr, port)
        if (existing != null) {
            if (route != null) updateProxyId(existing, route)
            return existing
        }
        val ip = getIpNetPort(ipstr).first ?: return null
        val normalized = padAndNormalize(ip)
        val normalizedRule = db.getCustomIpDetail(uid, normalized, port)
        if (normalizedRule != null) {
            if (route != null) updateProxyId(normalizedRule, route)
            return normalizedRule
        }
        return addIpRule(uid, ip, port, IpRuleStatus.NONE, route.orEmpty(), "")
    }

    suspend fun rewriteRoutes(rewrite: (String) -> String) {
        db.getIpRules().filter { it.proxyId.isNotEmpty() }.forEach { ci ->
            val route = rewrite(ci.proxyId)
            if (route == ci.proxyId) return@forEach
            if (ci.uid >= 0 || ci.uid == Constants.UID_EVERYBODY) {
                updateProxyId(ci, route)
            } else {
                ci.proxyId = route
                db.update(ci)
            }
        }
    }

    private fun hostAddr(ipstr: String, p: Int? = null): Pair<IPAddress, Int> {
        try {
            val ip: IPAddress? = IPAddressString(ipstr).address
            val port: Int = p ?: 0
            if (ip == null) {
                Logger.w(LOG_TAG_FIREWALL, "Invalid IP address; ip:port $ipstr:$port")
                return Pair(IPAddressString("0.0.0.0").address, 0)
            }
            return Pair(ip, port)
        } catch (e: Exception) { // AddressStringException, IncompatibleAddressException
            Logger.w(LOG_TAG_FIREWALL, "Invalid IP address; ip:port $ipstr:$p", e)
            return Pair(IPAddressString("0.0.0.0").address, 0)
        }
    }

    data class TreeVal(
        val uid: Int,
        val port: Int,
        val status: IpRuleStatus,
        val proxyId: String,
        val proxyCC: String
    )

    private fun convertStringToTreeVal(s: String): TreeVal? {
        try {
            val items = s.split(KV_SEP)
            if (items.size == 3) {
                // backward compatibility, return a default TreeVal
                val uid = items[0].toIntOrNull() ?: 0
                val port = items[1].toIntOrNull() ?: 0
                val status = IpRuleStatus.getStatus(items[2].toIntOrNull())
                return TreeVal(uid, port, status, "", "")
            }
            if (items.size != 5) {
                // backward compatibility, return a default TreeVal
                return null
            }
            val uid = items[0].toIntOrNull() ?: 0
            val port = items[1].toIntOrNull() ?: 0
            val status = IpRuleStatus.getStatus(items[2].toIntOrNull())
            val proxyId = items[3]
            val proxyCC = items[4]
            return TreeVal(uid, port, status, proxyId, proxyCC)
        } catch (e: Exception) {
            Logger.e(LOG_TAG_FIREWALL, "err converting string to TreeVal: $s, ${e.message}")
            return null
        }
    }

    suspend fun deleteRulesByUid(uid: Int) {
        db.getRulesByUid(uid).forEach {
            val pair = it.getCustomIpAddress() ?: return@forEach
            val ipaddr = pair.first
            val port = pair.second
            val k = normalize(ipaddr)
            if (!k.isNullOrEmpty()) {
                change("iptree.esc($k) for uid: ${it.uid}") { tree ->
                    tree.escLike(k, treeValLike(it.uid, port))
                }
            }
        }
        db.deleteRulesByUid(uid)
        Logger.i(LOG_TAG_FIREWALL, "deleted all ip rules for uid: $uid")
    }

    suspend fun deleteRules(list: List<CustomIp>) {
        list.forEach {
            val pair = it.getCustomIpAddress() ?: return@forEach
            val ipaddr = pair.first
            val port = pair.second
            val k = normalize(ipaddr)
            if (!k.isNullOrEmpty()) {
                change("iptree.esc($k) for uid: ${it.uid}") { tree ->
                    tree.escLike(k, treeValLike(it.uid, port))
                }
            }
        }
        db.deleteRules(list)
    }

    suspend fun deleteAllAppsRules() {
        db.deleteAllAppsRules()
        load() // those for all apps stay
    }

    suspend fun getObj(uid: Int, ipAddress: String, port: Int = 0): CustomIp? {
        return db.getCustomIpDetail(uid, ipAddress, port)
    }

    suspend fun mkCustomIp(uid: Int, ipAddress: String, port: Int = UNSPECIFIED_PORT): CustomIp {
        return makeCustomIp(
            uid = uid,
            ipAddress = ipAddress,
            port = port,
            status = IpRuleStatus.NONE,
            wildcard = false,
            proxyId = "",
            proxyCC = ""
        )
    }

    private fun makeCustomIp(
        uid: Int,
        ipAddress: String,
        port: Int?,
        status: IpRuleStatus,
        wildcard: Boolean = false,
        proxyId: String,
        proxyCC: String
    ): CustomIp {
        val customIp = CustomIp()
        customIp.ipAddress = ipAddress // empty for port-only rules, always normalized
        customIp.port = port ?: UNSPECIFIED_PORT
        customIp.protocol = ""
        customIp.isActive = true
        customIp.status = status.id
        customIp.wildcard = wildcard
        customIp.proxyId = proxyId
        customIp.proxyCC = proxyCC
        customIp.modifiedDateTime = System.currentTimeMillis()

        val ipaddr = customIp.getCustomIpAddress()?.first
        if (ipaddr == null) {
            Logger.w(LOG_TAG_FIREWALL, "Invalid IP address added")
            customIp.uid = uid
            customIp.ruleType = IPRuleType.IPV4.id
            return customIp
        }

        // TODO: is this needed in database?
        customIp.ruleType =
            if (ipaddr.isIPv6) {
                IPRuleType.IPV6.id
            } else {
                IPRuleType.IPV4.id
            }
        customIp.uid = uid
        return customIp
    }

    // chances of null pointer exception while converting the string object to
    // IPAddress().address ref: https://seancfoley.github.io/IPAddress/
    private fun padAndNormalize(ipaddr: IPAddress): String {
        var ipStr: String = ipaddr.toNormalizedString()
        try {
            if (ipaddr.isIPv4) {
                ipStr = padIpv4Cidr(ipaddr.toNormalizedString())
            }
            val pair = hostAddr(ipStr)
            // normalize() (which delegates to treeKey) returns null for wildcard
            // patterns whose range cannot be expressed as a single CIDR block —
            // e.g. *.255.255.255 because assignPrefixForSingleBlock()
            // returns null for such addresses. Collapsing to "" here would
            // silently corrupt the stored rule (empty ipAddress, displayed as
            // ":0", and an empty edit field). Fall back to the padded string so
            // the user-supplied wildcard is preserved in the database.  The rule
            // will simply be skipped by the CIDR-only ip trie (treeKey returns
            // null) rather than being silently destroyed.
            return normalize(pair.first) ?: ipStr
        } catch (e: NullPointerException) {
            Logger.e(Logger.LOG_TAG_VPN, "Invalid IP address added", e)
        }
        return "" // empty ips mean its a port-only rule
    }

    private fun padIpv4Cidr(cidr: String): String {
        // remove port number from the IP address
        // [192.x.y/24]:80
        // ip => [192.x.y/24]
        val ip = cidr.split(":")[0]
        // plaincidr => 192.x.y/24
        val hasbraces = ip.contains("[") and ip.contains("]")
        val plaincidr = ip.replace("[", "").replace("]", "")
        // parts => [192.x.y, 24]
        val parts = plaincidr.split("/")
        // ipparts => [192, x, y]
        val ipParts = parts[0].split(".").toMutableList()
        if (ipParts.size == 4) {
            return cidr
        }
        // Pad the IP address with zeros if not fully specified
        while (ipParts.size < 4) {
            // ipparts => [192, x, y, *]
            ipParts.add("*")
        }
        // Remove the last part of the IP address if it is 0
        // 192.x.y.0 => 192.x.y.*; 192.x.0.* => 192.x.*.*
        for (i in (ipParts.size - 1) downTo 0) {
            if (ipParts[i] == "*") {
                continue
            } else if (ipParts[i] == "0") {
                ipParts[i] = "*"
            } else {
                break
            }
        }
        // Reassemble the IP address; paddedIp => 192.x.y.*
        val paddedIp = ipParts.joinToString(".")
        // Reassemble the CIDR string
        if (parts.size == 1) return paddedIp
        return if (hasbraces) {
            "[$paddedIp/${parts[1]}]"
        } else {
            "$paddedIp/${parts[1]}"
        }
    }

    suspend fun getRulesByUid(uid: Int): List<CustomIp> {
        return db.getRulesByUid(uid)
    }

    /**
     * Canonicalizes prefixed [IPAddress] instances so equivalent representations map to a single
     * canonical rule:
     *  - Single-host prefixes (`1.2.3.4/32`, `2001:db8::1/128`) strip the redundant host prefix
     *    length so they match bare host rules (`1.2.3.4`, `2001:db8:0:0:0:0:0:1`).
     *  - Subnet prefixes with non-zero host bits (`192.168.1.5/24`, `2001:db8::5/32`) mask host
     *    bits via [IPAddress.toPrefixBlock] (`192.168.1.0/24`, `2001:db8::/32`) so they match
     *    canonical CIDR subnets and are enforceable by Firestack's CIDR-only ip trie.
     */
    fun canonicalizeIpAddress(ipaddr: IPAddress): IPAddress {
        if (!ipaddr.isPrefixed) return ipaddr
        val prefixLen = ipaddr.networkPrefixLength ?: return ipaddr
        return if (prefixLen >= ipaddr.bitCount) {
            ipaddr.withoutPrefixLength()
        } else {
            ipaddr.toPrefixBlock()
        }
    }

    fun normalizeIp(ipaddr: IPAddress): String {
        return padAndNormalize(ipaddr)
    }

    fun buildCustomIpRule(
        uid: Int,
        normalizedIp: String,
        port: Int,
        status: IpRuleStatus,
        protocol: String = "",
        proxyId: String = "",
        proxyCC: String = ""
    ): CustomIp {
        val c = makeCustomIp(uid, normalizedIp, port, status, wildcard = false, proxyId, proxyCC)
        c.protocol = protocol
        return c
    }

    suspend fun bulkUpsertIpRules(
        rules: List<CustomIp>,
        legacyRowsToDelete: List<CustomIp> = emptyList()
    ) {
        if (rules.isEmpty() && legacyRowsToDelete.isEmpty()) return
        db.replaceRulesInChunks(legacyRowsToDelete, rules, BULK_CHUNK_SIZE)
        legacyRowsToDelete.forEach { old ->
            val pair = old.getCustomIpAddress() ?: return@forEach
            val k = normalize(pair.first) ?: treeKey(old.ipAddress)
            if (!k.isNullOrEmpty()) {
                change("iptree.esc($k) for uid: ${old.uid}") { tree ->
                    tree.escLike(k, treeValLike(old.uid, pair.second))
                }
            }
        }
        rules.forEach { c ->
            val k = treeKey(c.ipAddress)
            if (!k.isNullOrEmpty()) {
                change("iptree.add($k) for uid: ${c.uid}") { tree ->
                    tree.escLike(k, treeValLike(c.uid, c.port))
                    tree.add(k, treeVal(c.uid, c.port, c.status, c.proxyId, c.proxyCC))
                    if (c.proxyCC.isNotEmpty()) selectedCCs = selectedCCs + c.proxyCC
                }
            }
        }
    }

    suspend fun addIpRule(uid: Int, ipstr: IPAddress, port: Int?, status: IpRuleStatus, proxyId: String, proxyCC: String): CustomIp {
        Logger.i(
            LOG_TAG_FIREWALL,
            "ip rule, add rule for ($uid) ip: $ipstr, $port with status: ${status.name}"
        )
        val normalizedIp = padAndNormalize(ipstr)
        // changing block/trust from another screen must not wipe the route set for this address
        val prev = if (proxyId.isEmpty() && proxyCC.isEmpty()) db.getCustomIpDetail(uid, normalizedIp, port ?: UNSPECIFIED_PORT) else null
        val c = makeCustomIp(uid, normalizedIp, port, status, wildcard = false, prev?.proxyId ?: proxyId, prev?.proxyCC ?: proxyCC)
        db.insert(c)
        val k = treeKey(normalizedIp)
        if (!k.isNullOrEmpty()) {
            change("iptree.add($k) for uid: $uid") { tree ->
                tree.escLike(k, treeValLike(uid, port ?: 0))
                val v = treeVal(uid, port ?: 0, status.id, c.proxyId, c.proxyCC)
                tree.add(k, v)
                Logger.debug(LOG_TAG_FIREWALL) { "iptree.add($k, $v)" }
            }
        }
        return c
    }

    suspend fun updateUids(uids: List<Int>, newUids: List<Int>) {
        val pairs =
            uids.zip(newUids)
                .filter { (oldUid, newUid) ->
                    oldUid != newUid &&
                        oldUid != Constants.UID_EVERYBODY &&
                        newUid != Constants.UID_EVERYBODY
                }
                .distinct()
        if (pairs.isEmpty()) return

        val ips = db.getIpRules()
        val activePairs = pairs.filter { (oldUid, _) -> ips.any { it.uid == oldUid } }
        if (activePairs.isEmpty()) return

        // Two-phase atomic remapping prevents rule clobbering or orphaned negative UIDs on crash
        // when two apps swap or chain UIDs (e.g. 10100 -> 10101 and 10101 -> 10100).
        db.remapUids(activePairs, TEMP_REMAP_UID_BASE)
        load()
        Logger.i(LOG_TAG_FIREWALL, "ip rules updated (${activePairs.size} uid mappings)")
    }

    suspend fun updateUid(oldUid: Int, newUid: Int) {
        db.updateUid(oldUid, newUid)
        load()
        Logger.i(LOG_TAG_FIREWALL, "ip rules updated for $oldUid to $newUid")
    }

    suspend fun replaceIpRule(
        prevRule: CustomIp,
        ipaddr: IPAddress,
        port: Int?,
        newStatus: IpRuleStatus,
        proxyId: String,
        proxyCC: String
    ) {
        val pair = prevRule.getCustomIpAddress()
        if (pair == null) {
            Logger.e(LOG_TAG_FIREWALL, "invalid IP address on replaceIpRule ${prevRule.ipAddress}, ${prevRule.port}")
            return
        }

        val prevIpaddr = pair.first
        val prevPort = pair.second
        // normalize() returns null for non-CIDR-able wildcards (e.g. *.255.255.255).
        // Fall back to the raw stored string so the old DB row can still be located
        // and deleted during an edit, otherwise the replacement silently leaks the
        // stale rule.
        val prevIpAddrStr = normalize(prevIpaddr) ?: prevRule.ipAddress
        val newIpAddrStr = padAndNormalize(ipaddr)
        Logger.i(
            LOG_TAG_FIREWALL,
            "ip rule, replace (${prevRule.uid}); ${prevIpAddrStr}:${prevPort}; new: $ipaddr:$port, ${newStatus.name}"
        )
        val isDeleted = db.deleteRule(prevRule.uid, prevIpAddrStr, prevRule.port)
        if (isDeleted == 0) {
            // delete didn't occur with normalized addr, use ip from prevRule obj
            db.deleteRule(prevRule.uid, prevRule.ipAddress, prevRule.port)
        }
        val newRule = makeCustomIp(prevRule.uid, newIpAddrStr, port, newStatus, wildcard = false, proxyId, proxyCC)
        db.insert(newRule)
        val pk = treeKey(prevIpAddrStr)
        if (!pk.isNullOrEmpty()) {
            change("iptree.escLike($pk) for uid: ${prevRule.uid}") { tree ->
                tree.escLike(pk, treeValLike(prevRule.uid, prevRule.port))
            }
        }
        val nk = treeKey(newIpAddrStr)
        if (!nk.isNullOrEmpty()) {
            change("iptree.add($nk) for uid: ${newRule.uid}") { tree ->
                tree.escLike(nk, treeValLike(newRule.uid, port ?: 0))
                tree.add(nk, treeVal(newRule.uid, port ?: 0, newStatus.id, proxyId, proxyCC))
            }
        }
    }

    // translated from go, net.SplitHostPort()
    class AddrError(val err: String, val addr: String) : Exception()

    fun addrErr(addr: String, why: String): Triple<String, String, Exception?> {
        return Triple("", "", AddrError(why, addr))
    }

    fun splitHostPort(hostport: String): Triple<String, String, Exception?> {
        val missingPort = "missing port in address"
        val tooManyColons = "too many colons in address"

        var host = ""
        var port = ""
        val err: Exception? = null
        var j = 0
        var k = 0

        // The port starts after the last colon.
        val i = hostport.lastIndexOf(':')
        if (i < 0) {
            return addrErr(hostport, missingPort)
        }

        if (hostport[0] == '[') {
            // Expect the first ']' just before the last ':'.
            val end = hostport.indexOf(']')
            if (end < 0) {
                return addrErr(hostport, "missing ']' in address")
            }
            when (end + 1) {
                hostport.length -> {
                    // There can't be a ':' behind the ']' now.
                    return addrErr(hostport, missingPort)
                }
                i -> {
                    // The expected result.
                }
                else -> {
                    // Either ']' isn't followed by a colon, or it is
                    // followed by a colon that is not the last one.
                    if (hostport[end + 1] == ':') {
                        return addrErr(hostport, tooManyColons)
                    }
                    return addrErr(hostport, missingPort)
                }
            }
            host = hostport.substring(1, end)
            j = 1
            k = end + 1 // there can't be a '[' resp. ']' before these positions
        } else {
            host = hostport.substring(0, i)
            if (host.contains(':')) {
                return addrErr(hostport, tooManyColons)
            }
        }
        if (hostport.substring(j).contains('[')) {
            return addrErr(hostport, "unexpected '[' in address")
        }
        if (hostport.substring(k).contains(']')) {
            return addrErr(hostport, "unexpected ']' in address")
        }

        port = hostport.substring(i + 1)
        return Triple(host, port, err)
    }

    /**
     * Returns true if the parsed address can be enforced by the CIDR-only ip
     * trie. Single addresses, CIDR notation, and wildcards that align to a
     * single CIDR block are always enforceable. Sequential ranges such as
     * "0.0.6.178-228" are enforceable only when their span aligns to a single
     * CIDR block (e.g. "1.2.252-255.*" => 1.2.252.0/22); anything else would
     * be rejected by the Go trie (see the crash in
     * Backend$proxyIpTree.add) and should be refused by the UI.
     */
    fun isCidrEnforceable(ipaddr: IPAddress?): Boolean {
        if (ipaddr == null) return false
        return try {
            if (!ipaddr.isMultiple) return true
            ipaddr.assignPrefixForSingleBlock() != null
        } catch (e: Exception) { // IncompatibleAddressException for non-prefix-block inputs
            Logger.w(LOG_TAG_FIREWALL, "err isCidrEnforceable, ${e.message}", e)
            false
        }
    }

    /**
     * Validates an explicit port segment when a `host:port` or `[ipv6]:port` separator was
     * supplied. Returns true when no explicit port is present, or when the explicit port is
     * numeric and within `0..65535`.
     */
    fun isValidExplicitPort(input: String, parsedPort: Int): Boolean {
        val hp = splitHostPort(input)
        return hp.first.isEmpty() || (hp.second.toIntOrNull() != null && parsedPort in 0..65535)
    }

    fun getIpNetPort(inp: String): Pair<IPAddress?, Int> {
        val h = splitHostPort(inp)
        var ipNet: IPAddress? = null
        var port = 0
        if (h.first.isEmpty()) {
            try {
                val ips = IPAddressString(inp)
                ips.validate()
                ipNet = ips.address
            } catch (e: Exception) {
                Logger.w(LOG_TAG_FIREWALL, "err: getIpNetPort, ${e.message}", e)
            }
        } else {
            try {
                ipNet = IPAddressString(h.first).address
                port = h.second.toIntOrNull() ?: 0
            } catch (e: Exception) {
                Logger.w(LOG_TAG_FIREWALL, "err: getIpNetPort, ${e.message}", e)
            }
        }
        return Pair(ipNet, port)
    }

    suspend fun tombstoneRulesByUid(oldUid: Int) {
        Logger.i(LOG_TAG_FIREWALL, "tombstone rules for uid: $oldUid")
        // here tombstone means negating the uid of the rule
        // this is used when the app is uninstalled, so that the rules are not deleted
        // but the uid is set to (-1 * uid), so that the rules are not applied
        val newUid = if (oldUid > 0) -1 * oldUid else oldUid
        if (newUid == oldUid) {
            Logger.w(LOG_TAG_FIREWALL, "tombstone: same uids, old: $oldUid, new: $newUid, no-op")
            return
        }
        db.tombstoneRulesByUid(oldUid, newUid)
        load()
    }

    fun joinIpNetPort(ipNet: String, port: Int = 0): String {
        return if (ipNet.contains(":") || ipNet.contains("/")) {
            "[$ipNet]:$port"
        } else {
            "$ipNet:$port"
        }
    }

    suspend fun stats(): String {
        val sb = StringBuilder()
        val treeLen = try {
            iptree.len()
        } catch (e: Exception) {
            Logger.e(LOG_TAG_FIREWALL, "err iptree.len()", e)
            -1L
        }
        sb.append("   iptree len: $treeLen\n")
        sb.append("   db len: ${db.getRulesCount()}\n")

        return sb.toString()
    }

    /** Whether a rule allows one of these addresses for a certain port only. */
    fun isPortRuleSetForIp(ipcsv: String, uid: Int): Boolean =
        ipcsv.split(",").any { ip ->
            val k = normalize(getIpNetPort(ip).first) ?: return@any false // ignore the port
            rulesAround(k, treeValLike(uid)).split(Backend.Vsep).any {
                val rule = convertStringToTreeVal(it)
                rule != null && rule.port != UNSPECIFIED_PORT &&
                    (rule.status == IpRuleStatus.TRUST || rule.status == IpRuleStatus.BYPASS_UNIVERSAL)
            }
        }
}
