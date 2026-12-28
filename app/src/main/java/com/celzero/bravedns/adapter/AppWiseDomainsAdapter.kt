// Changed for Rethink Multi in 2026, see NOTICE.
/*
 * Copyright 2021 RethinkDNS and its authors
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
package com.celzero.bravedns.adapter
import androidx.compose.runtime.*
import com.celzero.bravedns.ui.compose.appdetails.*
import com.celzero.bravedns.ui.compose.wireguard.WgAlertDialogBuilder

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.LifecycleOwner
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.celzero.bravedns.R
import com.celzero.bravedns.data.AppConnection
import com.celzero.bravedns.service.DomainRulesManager
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.ui.bottomsheet.AppDomainRulesBottomSheet
import com.celzero.bravedns.util.Constants.Companion.UID_EVERYBODY
import com.celzero.bravedns.util.UIUtils
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.removeBeginningTrailingCommas
import com.celzero.bravedns.util.Utilities.showToastUiCentered
import kotlin.math.log2

class AppWiseDomainsAdapter(
    val context: Context,
    val lifecycleOwner: LifecycleOwner,
    val uid: Int,
    val isActiveConn: Boolean = false
) :
    AppConnectionsPresenter(
        DIFF_CALLBACK
    ),
    AppDomainRulesBottomSheet.OnBottomSheetDialogFragmentDismiss {

    private var maxValue: Int = 0
    private var minPercentage: Int = INITIAL_MIN_PERCENTAGE

    companion object {
        private val DIFF_CALLBACK =
            object : DiffUtil.ItemCallback<AppConnection>() {

                override fun areItemsTheSame(
                    oldConnection: AppConnection,
                    newConnection: AppConnection
                ): Boolean =
                    oldConnection.uid == newConnection.uid &&
                        oldConnection.ipAddress == newConnection.ipAddress &&
                        oldConnection.appOrDnsName == newConnection.appOrDnsName


                override fun areContentsTheSame(
                    oldConnection: AppConnection,
                    newConnection: AppConnection
                ): Boolean = oldConnection == newConnection
            }

        private const val TAG = "AppWiseDomainsAdapter"
        private const val INITIAL_MIN_PERCENTAGE = 100
        private const val PERCENTAGE_MULTIPLIER = 100
    }



    @Composable
    override fun Row(index: Int, connection: AppConnection, revision: Int) {
        val state = remember(connection, revision) { AppDomainsRowState() }
        val holder = remember(connection, revision) { ConnectionDetailsViewHolder(state, index) }
        LaunchedEffect(holder) { holder.update(connection) }
        AppDomainsRowContent(state)
    }

    private fun calculatePercentage(c: Double): Int {
        val value = (log2(c) * PERCENTAGE_MULTIPLIER).toInt()
        // maxValue will be based on the count returned by db query (order by count desc)
        if (value > maxValue) {
            maxValue = value
        }
        return if (maxValue == 0) {
            0
        } else {
            val percentage = (value * PERCENTAGE_MULTIPLIER / maxValue)
            // minPercentage is used to show the progress bar when the percentage is 0
            if (percentage < minPercentage && percentage != 0) {
                minPercentage = percentage
            }
            percentage
        }
    }

    inner class ConnectionDetailsViewHolder(private val b: AppDomainsRowState, private val absoluteAdapterPosition: Int) {
        fun update(conn: AppConnection) {
            displayTransactionDetails(conn)
            setupClickListeners(conn)
        }

        private fun displayTransactionDetails(conn: AppConnection) {
            // handle active connections specially, no need to show progress bar,
            // asn info will be added in the appOrDnsName field
            if (isActiveConn) {
                b.progress.visibility = View.GONE
                b.acdCount.text = conn.count.toString()
                b.acdDomain.text = beautifyIpString(conn.ipAddress)
                if (conn.appOrDnsName.isNullOrEmpty()) {
                    b.acdIpAddress.text = ""
                } else {
                    b.acdIpAddress.text = conn.appOrDnsName
                }
                showFlagOrIcon(conn.flag)
                return
            }

            b.acdCount.text = conn.count.toString()
            b.acdDomain.text = conn.appOrDnsName.orEmpty()
            //b.acdFlag.text = conn.flag
            showFlagOrIcon(conn.flag)
            if (conn.ipAddress.isNotEmpty()) {
                b.acdIpAddress.visibility = View.VISIBLE
                b.acdIpAddress.text = beautifyIpString(conn.ipAddress)
            } else {
                b.acdIpAddress.visibility = View.GONE
            }
            updateStatusUi(conn)
        }

        private fun showFlagOrIcon(flag: String?) {
            b.acdFlag.text = flag.orEmpty()
            b.acdFlag.visibility = View.VISIBLE
        }

        private fun setupClickListeners(conn: AppConnection) {
            b.acdContainer.setOnClickListener {
                if (isActiveConn) {
                    showCloseConnectionDialog(conn)
                    return@setOnClickListener
                }
                // open bottom sheet to apply domain/ip rules
                openBottomSheet(conn)
            }
        }

        private fun showCloseConnectionDialog(appConn: AppConnection) {
            if (context !is AppCompatActivity) {
                Logger.w(LOG_TAG_UI, "$TAG err showing close connection dialog")
                return
            }

            Logger.v(LOG_TAG_UI, "$TAG show close connection dialog for uid: $uid")
            val dialog = WgAlertDialogBuilder(context, R.style.App_Dialog_NoDim)
                .setTitle(context.getString(R.string.close_conns_dialog_title))
                .setMessage(context.getString(R.string.close_conns_dialog_desc, appConn.ipAddress))
                .setPositiveButton(R.string.lbl_proceed) { _, _ ->
                    // close the connection
                    VpnController.closeConnectionsByUidDomain(appConn.uid, appConn.ipAddress, "app-wise-domains-manual-close")
                    Logger.i(
                        LOG_TAG_UI,
                        "$TAG closed connection for uid: ${appConn.uid}, domain: ${appConn.appOrDnsName}"
                    )
                    showToastUiCentered(
                        context,
                        context.getString(R.string.config_add_success_toast),
                        Toast.LENGTH_LONG
                    )
                }
                .setNegativeButton(R.string.lbl_cancel, null)
                .create()
            dialog.setCancelable(true)
            dialog.setCanceledOnTouchOutside(true)
            dialog.show()
        }

        private fun openBottomSheet(appConn: AppConnection) {
            if (context !is AppCompatActivity) {
                Logger.w(LOG_TAG_UI, "$TAG err opening the app conn bottom sheet")
                return
            }

            if (isActiveConn) {
                Logger.i(LOG_TAG_UI, "$TAG active connection - no bottom sheet")
                return
            }

            Logger.v(LOG_TAG_UI, "$TAG open bottom sheet for uid: $uid, ip: ${appConn.ipAddress}, domain: ${appConn.appOrDnsName}")
            val bottomSheetFragment = AppDomainRulesBottomSheet()
            // Fix: free-form window crash
            // all BottomSheetDialogFragment classes created must have a public, no-arg constructor.
            // the best practice is to simply never define any constructors at all.
            // so sending the data using Bundles
            val bundle = Bundle()
            bundle.putInt(AppDomainRulesBottomSheet.UID, uid)
            bundle.putString(AppDomainRulesBottomSheet.DOMAIN, appConn.appOrDnsName)
            bottomSheetFragment.arguments = bundle
            // Fix: Validate position before passing to avoid IndexOutOfBoundsException
            val currentPosition = absoluteAdapterPosition
            if (currentPosition != RecyclerView.NO_POSITION) {
                bottomSheetFragment.dismissListener(this@AppWiseDomainsAdapter, currentPosition)
            } else {
                // Position is invalid, pass -1 to indicate refresh should be used
                Logger.w(LOG_TAG_UI, "$TAG invalid adapter position when opening bottom sheet")
                bottomSheetFragment.dismissListener(this@AppWiseDomainsAdapter, RecyclerView.NO_POSITION)
            }
            bottomSheetFragment.show(context.supportFragmentManager, bottomSheetFragment.tag)
        }

        private fun beautifyIpString(d: String): String {
            // replace two commas in the string to one
            // add space after all the commas
            return removeBeginningTrailingCommas(d).replace(",,", ",").replace(",", ", ")
        }

        private fun resolveDomainStatus(domain: String): DomainRulesManager.Status {
            val status = DomainRulesManager.status(domain, uid)
            if (status != DomainRulesManager.Status.NONE) return status
            return DomainRulesManager.status(domain, UID_EVERYBODY)
        }

        private fun updateStatusUi(conn: AppConnection) {
            if (conn.appOrDnsName.isNullOrEmpty()) {
                b.progress.visibility = View.GONE
                return
            }
            val status = resolveDomainStatus(conn.appOrDnsName)
            Logger.vv(LOG_TAG_UI, "$TAG domain: ${conn.appOrDnsName}, status: $status")
            when (status) {
                DomainRulesManager.Status.NONE -> {
                    b.progress.setIndicatorColor(
                        UIUtils.fetchColor(context, R.attr.colorOnSurfaceVariant)
                    )
                }
                DomainRulesManager.Status.BLOCK -> {
                    b.progress.setIndicatorColor(
                        UIUtils.fetchToggleBtnColors(context, R.color.accentBad)
                    )
                }
                DomainRulesManager.Status.TRUST -> {
                    b.progress.setIndicatorColor(
                        UIUtils.fetchToggleBtnColors(context, R.color.accentGood)
                    )
                }
            }

            var p = calculatePercentage(conn.count.toDouble())
            if (p == 0) {
                p = minPercentage / 2
            }

            if (Utilities.isAtleastN()) {
                b.progress.setProgress(p, true)
            } else {
                b.progress.progress = p
            }
        }
    }

    override fun notifyDataset(position: Int) {
        // PagingDataAdapter does not support manual notifyItem* calls.
        // Calling notifyItemChanged on a PagingDataAdapter can cause
        // RecyclerView inconsistency crashes (IndexOutOfBoundsException).
        refresh()
    }
}
