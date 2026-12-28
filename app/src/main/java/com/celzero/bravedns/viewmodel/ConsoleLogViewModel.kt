// Changed for Rethink Multi in 2026, see NOTICE.
/*
 * Copyright 2024 RethinkDNS and its authors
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
package com.celzero.bravedns.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.room.InvalidationTracker
import com.celzero.bravedns.database.ConsoleLog
import com.celzero.bravedns.database.ConsoleLogDAO
import com.celzero.bravedns.database.ConsoleLogDatabase
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

/** Presents the newest console logs, reloaded (debounced) as new ones are written. */
class ConsoleLogViewModel(
    private val dao: ConsoleLogDAO,
    private val consoleDb: ConsoleLogDatabase,
) : ViewModel() {

    private data class QueryParams(
        val filter: String = "",
        val minLevel: Int = 0,
        val sessionId: Long = 0L,
    )

    companion object {
        // newest N rows; matches the bug-report console log export cap
        private const val MAX_UI_LOG_ROWS = 10_000
        // batch rapid table invalidations (high-frequency console flushes) into one reload
        private const val RELOAD_DEBOUNCE_MS = 500L
    }

    private val queryParams = MutableStateFlow(QueryParams())

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    val logs: LiveData<PagingData<ConsoleLog>> = queryParams
        .flatMapLatest { params ->
            flow {
                emit(load(params))
                // reload whenever a row is written
                tableInvalidations().collect {
                    emit(load(params))
                }
            }
        }
        .cachedIn(viewModelScope)
        .asLiveData()

    /** Emits whenever ConsoleLog changes, coalesced by [RELOAD_DEBOUNCE_MS]. */
    @OptIn(FlowPreview::class)
    private fun tableInvalidations(): Flow<Long> = callbackFlow {
        val consoleObserver = object : InvalidationTracker.Observer("ConsoleLog") {
            override fun onInvalidated(tables: Set<String>) {
                trySend(System.currentTimeMillis())
            }
        }
        consoleDb.invalidationTracker.addObserver(consoleObserver)
        awaitClose { consoleDb.invalidationTracker.removeObserver(consoleObserver) }
    }.debounce(RELOAD_DEBOUNCE_MS.milliseconds)

    private suspend fun load(params: QueryParams): PagingData<ConsoleLog> {
        val input = "%${params.filter}%"
        val logs = try {
            withContext(Dispatchers.IO) { dao.getLogsForUi(input, params.minLevel, MAX_UI_LOG_ROWS) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.e(LOG_TAG_UI, "err loading console logs: ${e.message}")
            emptyList()
        }
        return PagingData.from(logs)
    }

    /**
     * Oldest timestamp (0 = none); drives the "logs since" header.
     */
    suspend fun sinceTime(): Long {
        return try {
            withContext(Dispatchers.IO) { dao.sinceTime() }
        } catch (e: Exception) {
            Logger.e(LOG_TAG_UI, "err getting since time: ${e.message}")
            0L
        }
    }

    fun setLogLevel(level: Long) {
        queryParams.value = queryParams.value.copy(minLevel = level.toInt())
    }

    fun setFilter(filter: String) {
        queryParams.value = queryParams.value.copy(filter = filter)
    }

    fun restartLogStream() {
        queryParams.value = queryParams.value.copy(sessionId = queryParams.value.sessionId + 1)
    }
}
