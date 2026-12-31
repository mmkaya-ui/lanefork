// Changed for Lanefork in 2026, see NOTICE.
/*
 * Copyright 2022 RethinkDNS and its authors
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

import com.celzero.bravedns.util.Logger.LOG_BATCH_LOGGER
import android.content.Context
import android.util.Log
import com.celzero.bravedns.data.ConnTrackerMetaData
import com.celzero.bravedns.data.ConnectionSummary
import com.celzero.bravedns.database.ConnectionTracker
import com.celzero.bravedns.database.ConnectionTrackerRepository
import com.celzero.bravedns.database.ConsoleLog
import com.celzero.bravedns.database.ConsoleLogRepository
import com.celzero.bravedns.database.DnsLog
import com.celzero.bravedns.database.DnsLogRepository
import com.celzero.bravedns.database.RethinkLog
import com.celzero.bravedns.database.RethinkLogRepository
import com.celzero.bravedns.util.Daemons
import com.celzero.bravedns.util.NetLogBatcher
import com.celzero.firestack.backend.DNSSummary
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import java.util.Calendar

class NetLogTracker
internal constructor(
    context: Context,
    connectionTrackerRepository: ConnectionTrackerRepository,
    rethinkLogRepository: RethinkLogRepository,
    dnsLogRepository: DnsLogRepository,
    consoleLogRepository: ConsoleLogRepository,
    private val persistentState: PersistentState
) : KoinComponent {

    // lives as long as the app: rows still have to be written once the scope of the vpn has ended
    private val own = CoroutineScope(SupervisorJob() + CoroutineExceptionHandler { _, e ->
        Log.e(LOG_BATCH_LOGGER, "tracker: ${e.message}", e)
    })

    private val dnsdb: DnsLogTracker = DnsLogTracker(dnsLogRepository, persistentState, context)
    private val ipdb: IPTracker =
        IPTracker(connectionTrackerRepository, rethinkLogRepository, context)
    private val consoleLogDb: ConsoleLogManager = ConsoleLogManager(consoleLogRepository)

    @Volatile private var dnsBatcher: NetLogBatcher<DnsLog, Nothing>? = null
    @Volatile private var ipBatcher: NetLogBatcher<ConnectionTracker, ConnectionSummary>? = null
    @Volatile private var rrBatcher: NetLogBatcher<RethinkLog, ConnectionSummary>? = null
    @Volatile private var consoleLogBatcher: NetLogBatcher<ConsoleLog, Nothing>? = null

    // dispatch buffer to consumer if greater than batch size for dns, ip and rr logs
    // expected per row size is 100 bytes to 500 bytes, so a batch of 40 rows is around 4KB to 20KB
    private val logBatchSize = 40
    // batches that may wait while the database is busy, about 2,600 rows of each kind
    private val logQueueSize = 64
    // dispatch buffer to consumer if greater than batch size, for console logs
    private val consoleLogBatchSize = 4096
    private val consoleLogQueueSize = 2

    // a single thread to run sig and batch co-routines in;
    // to avoid use of mutex/semaphores over shared-state
    // looper is never closed / canceled and is always active
    private val looper = Daemons.make("netl")

    private val consoleLogLooper = Daemons.make("consl")

    /** Collects from now on until [s] ends, and then still writes what was collected. */
    suspend fun restart(s: CoroutineScope) {
        serializer("restart", looper) {
            // create new batchers on every new scope as their lifecycle is tied to the scope
            val b1 = NetLogBatcher<DnsLog, Nothing>("dns", looper, logBatchSize, logQueueSize, dnsdb::insertBatch)
            val b2 =
                NetLogBatcher<ConnectionTracker, ConnectionSummary>(
                    "ip",
                    looper,
                    logBatchSize,
                    logQueueSize,
                    ipdb::insertBatch,
                    ipdb::updateBatch
                )
            val b3 =
                NetLogBatcher<RethinkLog, ConnectionSummary>(
                    "rr",
                    looper,
                    logBatchSize,
                    logQueueSize,
                    ipdb::insertRethinkBatch,
                    ipdb::updateRethinkBatch
                )
            val b4 =
                NetLogBatcher<ConsoleLog, Nothing>(
                    "console",
                    consoleLogLooper,
                    consoleLogBatchSize,
                    consoleLogQueueSize,
                    consoleLogDb::insertBatch
                )
            val new = listOf(b1, b2, b3, b4)
            new.forEach { it.begin(own) }

            val old = listOfNotNull(dnsBatcher, ipBatcher, rrBatcher, consoleLogBatcher)
            dnsBatcher = b1
            ipBatcher = b2
            rrBatcher = b3
            consoleLogBatcher = b4
            old.forEach { it.close() }

            // closes its own batchers only: when the service starts again at once, the new ones may
            // be in place before the old scope has ended. Undispatched, or it would never run in a
            // scope that has ended already.
            s.launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    // behind the rows that are on their way through looper
                    own.launch(looper) { new.forEach { it.close() } }
                }
            }
            Log.d(LOG_BATCH_LOGGER, "tracker: restart, $s")
        }
    }

    /** What is not written yet must not come back after the user has cleared the log. */
    suspend fun forgetConnections() {
        ipBatcher?.forget()
    }

    suspend fun forgetOwnConnections() {
        rrBatcher?.forget()
    }

    suspend fun forgetDns() {
        dnsBatcher?.forget()
    }

    fun writeIpLog(info: ConnTrackerMetaData) {
        if (!persistentState.logsEnabled) return

        serializer("writeIpLog", looper) {
            val connTracker = ipdb.makeConnectionTracker(info)
            ipBatcher?.add(connTracker)
        }
    }

    fun writeRethinkLog(info: ConnTrackerMetaData) {
        if (!persistentState.logsEnabled) return

        serializer("writeRethinkLog", looper) {
            val rlog = ipdb.makeRethinkLogs(info)
            rrBatcher?.add(rlog)
        }
    }

    fun updateIpSummary(summary: ConnectionSummary) {
        if (!persistentState.logsEnabled) return

        serializer("updateIpSmm", looper) {
            val s =
                if (summary.targetIp?.isNotEmpty() == true) {
                    ipdb.makeSummaryWithTarget(summary)
                } else {
                    summary
                }

            ipBatcher?.update(s)
        }
    }

    fun updateRethinkSummary(summary: ConnectionSummary) {
        if (!persistentState.logsEnabled) return

        serializer("updateRethinkSmm", looper) {
            val s =
                if (summary.targetIp?.isNotEmpty() == true) {
                    ipdb.makeSummaryWithTarget(summary)
                } else {
                    summary
                }

            rrBatcher?.update(s)
        }
    }

    // now, this method is doing multiple things which should be removed.
    // fixme: should intend to only write the logs to database.
    fun processDnsLog(summary: DNSSummary) {
        val transaction = dnsdb.processOnResponse(summary)

        transaction.responseCalendar = Calendar.getInstance()

        if (!persistentState.logsEnabled) return

        serializer("writeDnsLog", looper) {
            val dnsLog = dnsdb.makeDnsLogObj(transaction)
            dnsBatcher?.add(dnsLog)
        }
    }

    fun writeConsoleLog(log: ConsoleLog) {
        serializer("writeConsoleLog", consoleLogLooper) {
            consoleLogBatcher?.add(log)
        }
    }

    private fun serializer(s: String, e: ExecutorCoroutineDispatcher, f: suspend () -> Unit) =
        own.launch(CoroutineName(s) + e) { f() }
}
