// Changed for Lanefork in 2026, see NOTICE.
/* Copyright 2026 RethinkDNS and its authors. Licensed under Apache-2.0. */
package com.celzero.bravedns.ui.compose.rules

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.celzero.bravedns.R
import com.celzero.bravedns.database.*
import com.celzero.bravedns.service.DomainRulesManager
import com.celzero.bravedns.service.EventLogger
import com.celzero.bravedns.service.IpRulesManager
import com.celzero.bravedns.ui.activity.CustomRulesActivity
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.bravedns.util.Utilities
import inet.ipaddr.IPAddress
import kotlinx.coroutines.*
import java.io.Serializable

internal class CustomRuleActions(
    private val context: Context,
    private val owner: LifecycleOwner,
    private val logger: EventLogger,
    private val domain: Boolean,
    private val uid: Int,
    private val rules: CustomRulesActivity.RULES,
    private val state: RulesPageState,
    private val port: CustomRulePort = ManagerCustomRulePort,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main
) {
    fun submit(block: Boolean) { if (domain) submitDomain(block) else submitIp(block) }

    /** Adds the address without blocking or trusting it, then [open]s it to pick its vpn. */
    fun submitForRoute(open: (Serializable) -> Unit) {
        val input = state.input
        if (domain) {
            val type = state.domainType
            val normalized = validDomain(input, type) ?: return
            done(open) { port.ruleForDomain(normalized, type, uid) }
        } else {
            owner.lifecycleScope.launch(mainDispatcher) {
                val (ip, number) = validIp(input) ?: return@launch
                done(open) { port.ruleForIp(uid, ip, number) }
            }
        }
    }
    private fun done(open: (Serializable) -> Unit, rule: suspend () -> Serializable?) {
        owner.lifecycleScope.launch(mainDispatcher) {
            val item = withContext(ioDispatcher) { rule() } ?: return@launch
            close()
            open(item)
        }
    }
    /** The rule is saved: a window that stayed open would look as if nothing had happened. */
    private fun close() { state.input = ""; state.error = null; state.editorOpen = false }
    private suspend fun validIp(input: String): Pair<IPAddress, Int>? {
        val value = port.normalize(input)
        val (ip, number) = withContext(ioDispatcher) { port.parseIp(value) }
        if (ip == null || value.isEmpty()) { state.error = R.string.ci_dialog_error_invalid_ip; return null }
        if (!port.isCidrEnforceable(ip)) { state.error = R.string.ci_dialog_error_invalid_cidr; return null }
        return Pair(ip, number)
    }
    private fun validDomain(input: String, type: DomainRulesManager.DomainType): String? {
        state.error = when (val result = DomainRulesManager.validateDomainInput(input, type)) {
            is DomainRulesManager.DomainValidationResult.Valid -> { state.error = null; return port.normalize(result.normalizedDomain) }
            DomainRulesManager.DomainValidationResult.InvalidNonAscii -> R.string.cd_dialog_error_non_ascii
            DomainRulesManager.DomainValidationResult.InvalidWildcard -> R.string.cd_dialog_error_invalid_wildcard
            DomainRulesManager.DomainValidationResult.InvalidDomain -> R.string.cd_dialog_error_invalid_domain
        }
        return null
    }
    private fun submitIp(block: Boolean) {
        val previous = state.editing as? CustomIp
        val status = ipActionStatus(block, previous?.uid ?: uid)
        val input = state.input
        owner.lifecycleScope.launch(mainDispatcher) {
            val (ip, number) = validIp(input) ?: return@launch
            close()
            if (previous == null) {
                io { port.addIp(uid, ip, number, status) }
                toast(R.string.ci_dialog_added_success)
                log("Added IP rule: $ip, Port: $number, Status: $status, UID: $uid")
            } else {
                io { port.replaceIp(previous, ip, number, status) }
                log("Updated Custom IP rule: Prev[$previous], New[IP: $ip, Port: $number, Status: $status]")
            }
        }
    }
    private fun submitDomain(block: Boolean) {
        val previous = state.editing as? CustomDomain
        val type = state.domainType
        val status = if (block) DomainRulesManager.Status.BLOCK else DomainRulesManager.Status.TRUST
        val input = if (previous == null) state.input else state.input.trim()
        val normalized = validDomain(input, type) ?: return
        close()
        if (previous == null) {
            io { port.addDomain(normalized, status, type, uid) }
            toast(R.string.cd_toast_added)
            log("Added domain: $normalized, Type: $type, Status: $status, UID: $uid")
        } else io {
            port.replaceDomain(normalized, status, type, previous)
            withContext(mainDispatcher) { toast(R.string.cd_toast_edit) }
            log("Custom domain insert/update $normalized, status: $status")
        }
    }
    fun deleteConfirmed() {
        state.deleteOpen = false
        io {
            val selected = state.selected.toList()
            if (domain) {
                val items = selected.filterIsInstance<CustomDomain>()
                if (items.isNotEmpty()) {
                    withContext(mainDispatcher) { state.clearSelection() }
                    port.deleteDomains(items)
                    log("Deleted domains: $items, Rule: $rules, UID: $uid")
                } else if (rules == CustomRulesActivity.RULES.APP_SPECIFIC_RULES) {
                    port.deleteDomainsByUid(uid); log("Deleted all domains for UID: $uid")
                } else { port.deleteAllDomains(); log("Deleted all custom domain rules") }
            } else {
                val items = selected.filterIsInstance<CustomIp>()
                if (items.isNotEmpty()) {
                    port.deleteIps(items)
                    withContext(mainDispatcher) { state.clearSelection() }
                    log("Deleted IP rules: $items")
                } else if (rules == CustomRulesActivity.RULES.APP_SPECIFIC_RULES) {
                    port.deleteIpsByUid(uid); log("Deleted all IP rules for UID: $uid")
                } else { port.deleteAllIps(); log("Deleted all IP rules for all apps") }
            }
        }
        toast(if (domain) R.string.cd_deleted_toast else R.string.univ_ip_delete_toast_success)
    }
    private fun toast(id: Int) = Utilities.showToastUiCentered(context, context.getString(id), Toast.LENGTH_SHORT)
    private fun log(details: String) = logger.log(EventType.FW_RULE_MODIFIED, Severity.LOW, if (domain) "Custom Domain" else "Custom IP", EventSource.UI, false, details)
    private fun io(block: suspend () -> Unit) { owner.lifecycleScope.launch(ioDispatcher) { block() } }
}
internal fun ipActionStatus(block: Boolean, uid: Int): IpRulesManager.IpRuleStatus = when {
    block -> IpRulesManager.IpRuleStatus.BLOCK
    uid == UID_EVERYBODY -> IpRulesManager.IpRuleStatus.BYPASS_UNIVERSAL
    else -> IpRulesManager.IpRuleStatus.TRUST
}
