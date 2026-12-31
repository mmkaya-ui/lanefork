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

package com.celzero.bravedns.util

import android.util.Log
import com.celzero.bravedns.util.Logger.LOG_BATCH_LOGGER
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

/**
 * Collects rows and hands them on in batches: once there are [batchSize] of them, or after a short
 * time. Everything but the writing happens on [looper], which must have a single thread.
 *
 * Rows and their updates go through one queue, so that an update never overtakes the row that it is
 * for. The queue holds [queueSize] batches; only when the database is that far behind, the oldest are
 * given up, and that is logged. The scope of [begin] must outlive [close], which still writes what
 * was collected.
 */
class NetLogBatcher<T, V>(
    private val tag: String,
    private val looper: CoroutineDispatcher,
    private val batchSize: Int,
    private val queueSize: Int,
    private val processor: suspend (List<T>) -> Unit,
    private val updator: suspend (List<V>) -> Unit = { _ -> },
) {
    companion object {
        private const val DEBUG = false

        // wait time before dispatching a batch, regardless of its size
        // signal waits min waitms and max waitms*2
        private const val WAIT_MS = 2500L
    }

    private class Batch<T, V>(val rows: List<T>, val updates: List<V>, val era: Int)

    private val nprod = CoroutineName(tag + "Producer") // batches writes
    private val nsig = CoroutineName(tag + "Signal")
    private val ncons = CoroutineName(tag + "Consumer") // writes batches to db

    // the fields below are for looper only

    // number of the batch that is being collected
    private var lsn = 0
    private var rows = mutableListOf<T>()
    private var updates = mutableListOf<V>()
    private var closed = false

    // goes up with each forget: batches of an earlier era are not written any more
    @Volatile private var era = 0
    private val writing = Mutex()

    private val queue =
        Channel<Batch<T, V>>(queueSize, BufferOverflow.DROP_OLDEST) {
            Log.w(LOG_BATCH_LOGGER, "$tag; database too slow, gave up ${it.rows.size} rows, ${it.updates.size} updates")
        }

    // signal channel, holds at most 1 signal, and drops the oldest
    private val signal = Channel<Int>(Channel.Factory.CONFLATED)

    fun begin(scope: CoroutineScope) {
        scope.launch(looper + nsig) { sig() }
        scope.launch(Dispatchers.IO + ncons) { consume() }
    }

    /** Takes no more rows, and has those that wait written. */
    suspend fun close() =
        withContext(NonCancellable + looper) {
            if (closed) return@withContext
            swap("close")
            closed = true
            signal.close()
            queue.close() // what is in it is still received
            logd { "end" }
        }

    /**
     * Drops what is not written yet, for when the user clears the log. A batch that is being written
     * right now is waited for: it is in the database when this returns, and is cleared with the rest.
     */
    suspend fun forget() {
        withContext(looper) {
            rows = mutableListOf()
            updates = mutableListOf()
            lsn += 1
            era += 1
        }
        writing.withLock {}
    }

    private suspend fun consume() {
        for (b in queue) {
            writing.withLock {
                if (b.era == era) {
                    write("rows", b.rows, processor)
                    write("updates", b.updates, updator)
                }
            }
        }
    }

    private suspend fun <R> write(what: String, list: List<R>, to: suspend (List<R>) -> Unit) {
        if (list.isEmpty()) return
        try {
            to(list)
        } catch (e: Exception) {
            Log.e(LOG_BATCH_LOGGER, "$tag; ${list.size} $what not written: ${e.message}")
        }
    }

    private inline fun logd(msg: () -> String) {
        // write batcher logs only in DEBUG mode to avoid log spam
        if (DEBUG) Log.d(LOG_BATCH_LOGGER, "$tag; ${msg()}")
    }

    private fun swap(reason: String) {
        lsn += 1
        if (rows.isEmpty() && updates.isEmpty()) return
        logd { "swap ($lsn) rows: ${rows.size}, updates: ${updates.size}, reason: $reason" }
        queue.trySend(Batch(rows, updates, era))
        rows = mutableListOf()
        updates = mutableListOf()
    }

    suspend fun add(payload: T) = collect("add") { rows.add(payload); rows.size }

    suspend fun update(payload: V) = collect("update") { updates.add(payload); updates.size }

    private suspend fun collect(what: String, put: () -> Int) =
        withContext(looper + nprod) {
            if (closed) {
                logd { "$what skip, closed" }
                return@withContext
            }
            val size = put()
            // if the batch size is met, dispatch it to the consumer
            if (size >= batchSize) {
                swap("$what-full")
            } else if (size == 1) {
                signal.trySend(lsn) // start tracking 'lsn'; fails only if closed
            }
        }

    private suspend fun sig() {
        // consume all signals
        for (tracklsn in signal) {
            // dispatched meanwhile
            if (tracklsn < lsn) continue
            // wait for the batch to fill
            delay(WAIT_MS.milliseconds)
            // it did not, but time's up...
            if (lsn == tracklsn) swap("signal-timeout")
        }
    }
}
