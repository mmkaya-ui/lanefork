// Changed for Rethink Multi in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.rules

import com.celzero.bravedns.database.CustomDomain
import com.celzero.bravedns.database.CustomIp
import com.celzero.bravedns.service.DomainRulesManager
import com.celzero.bravedns.service.IpRulesManager
import com.celzero.bravedns.util.Utilities
import inet.ipaddr.IPAddress

/** Fakeable UI boundary. Production delegates to the original rule managers. */
internal interface CustomRulePort {
    fun normalize(input: String): String
    fun parseIp(input: String): Pair<IPAddress?, Int>
    fun isCidrEnforceable(ip: IPAddress?): Boolean
    suspend fun addIp(uid: Int, ip: IPAddress, port: Int, status: IpRulesManager.IpRuleStatus)
    suspend fun replaceIp(previous: CustomIp, ip: IPAddress, port: Int, status: IpRulesManager.IpRuleStatus)
    suspend fun addDomain(domain: String, status: DomainRulesManager.Status, type: DomainRulesManager.DomainType, uid: Int)
    suspend fun replaceDomain(domain: String, status: DomainRulesManager.Status, type: DomainRulesManager.DomainType, previous: CustomDomain)
    /** The rule for this address as it is, or a new one that neither blocks nor trusts. */
    suspend fun ruleForDomain(domain: String, type: DomainRulesManager.DomainType, uid: Int): CustomDomain
    suspend fun ruleForIp(uid: Int, ip: IPAddress, port: Int): CustomIp?
    suspend fun deleteIps(items: List<CustomIp>)
    suspend fun deleteIpsByUid(uid: Int)
    suspend fun deleteAllIps()
    suspend fun deleteDomains(items: List<CustomDomain>)
    suspend fun deleteDomainsByUid(uid: Int)
    suspend fun deleteAllDomains()
}
internal object ManagerCustomRulePort : CustomRulePort {
    override fun normalize(input: String) = Utilities.removeLeadingAndTrailingDots(input)
    override fun parseIp(input: String) = IpRulesManager.getIpNetPort(input)
    override fun isCidrEnforceable(ip: IPAddress?) = IpRulesManager.isCidrEnforceable(ip)
    override suspend fun addIp(uid: Int, ip: IPAddress, port: Int, status: IpRulesManager.IpRuleStatus) { IpRulesManager.addIpRule(uid, ip, port, status, proxyId = "", proxyCC = "") }
    override suspend fun replaceIp(previous: CustomIp, ip: IPAddress, port: Int, status: IpRulesManager.IpRuleStatus) { IpRulesManager.replaceIpRule(previous, ip, port, status, previous.proxyId, previous.proxyCC) }
    override suspend fun addDomain(domain: String, status: DomainRulesManager.Status, type: DomainRulesManager.DomainType, uid: Int) { DomainRulesManager.addDomainRule(domain, status, type, uid = uid) }
    override suspend fun replaceDomain(domain: String, status: DomainRulesManager.Status, type: DomainRulesManager.DomainType, previous: CustomDomain) { DomainRulesManager.updateDomainRule(domain, status, type, previous) }
    override suspend fun ruleForDomain(domain: String, type: DomainRulesManager.DomainType, uid: Int) = DomainRulesManager.setRoute(uid, domain, type, null)
    override suspend fun ruleForIp(uid: Int, ip: IPAddress, port: Int) = IpRulesManager.setRoute(uid, ip.toNormalizedString(), port, null)
    override suspend fun deleteIps(items: List<CustomIp>) { IpRulesManager.deleteRules(items) }
    override suspend fun deleteIpsByUid(uid: Int) { IpRulesManager.deleteRulesByUid(uid) }
    override suspend fun deleteAllIps() { IpRulesManager.deleteAllAppsRules() }
    override suspend fun deleteDomains(items: List<CustomDomain>) { DomainRulesManager.deleteRules(items) }
    override suspend fun deleteDomainsByUid(uid: Int) { DomainRulesManager.deleteRulesByUid(uid) }
    override suspend fun deleteAllDomains() { DomainRulesManager.deleteAllRules() }
}
